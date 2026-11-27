# 上传文件清理脚本（I6）
#
# 用途：把 uploads/ 里的文件按「归属是否还存在」分类，只删除确定已废弃的。
#       判据只有两种（见 开发文档/优化方案-I6-上传孤儿清理.md）：
#         1) 归属已不存在：位于 avatars/ 下、但不是任何账号的当前头像
#         2) 用户点名：由 -File 给出的清单（不自动判定，人工确认后执行）
#       「多久没被引用」不构成删除理由——无引用的文件只进报表，不自动删。
#
# 特性：幂等；默认只出报表不动文件；-Force 才真删，且删前用 docker cp 逐个备份。
#
# 注意：文件必须保存为 UTF-8 with BOM，否则 Windows PowerShell 5.1 会按 GBK 解析、中文报错。
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/cleanup-uploads.ps1
#       只出报表：在用 / 可自动删 / 待点名 三张清单
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/cleanup-uploads.ps1 -Mode avatars -Force
#       删除「非当前头像」的历史头像（当前通常为 0 个）
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/cleanup-uploads.ps1 -Mode list -File E:\blog\personal\_shots\purge-list.txt -Force
#       按清单删除（清单每行一个路径或文件名前 8 位）

param(
    [string]$UserContainer = "blog-user",
    [string]$PgContainer   = "blog-postgres",
    [string]$DbUser        = "postgres",
    [ValidateSet("report", "avatars", "list")]
    [string]$Mode = "report",
    [string]$File = "",
    [switch]$Force,
    [string]$BackupDir = "E:\blog\backup-git\uploads-purged"
)

$ErrorActionPreference = "Stop"

$UploadRoot = "/app/uploads"

function Invoke-Psql([string]$db, [string]$sql) {
    $out = docker exec $PgContainer psql -U $DbUser -d $db -t -A -c $sql 2>&1
    if ($LASTEXITCODE -ne 0) { throw "psql 执行失败（$db）：$out" }
    return @($out)
}

# 从一段文本里抽出所有 /uploads/... 路径（兼容裸路径与 JSON 数组两种形态）
function Get-UploadPaths([string]$text) {
    if ([string]::IsNullOrWhiteSpace($text)) { return @() }
    $ms = [regex]::Matches($text, '/uploads/[^\s"''<>\],]+')
    return @($ms | ForEach-Object { $_.Value })
}

Write-Host "== 1/5 枚举磁盘文件 ==" -ForegroundColor Cyan
$raw = docker exec $UserContainer find $UploadRoot -type f -printf '%p|%s|%TY-%Tm-%Td\n' 2>&1
if ($LASTEXITCODE -ne 0) { throw "列举文件失败：$raw" }
$files = @()
foreach ($line in @($raw)) {
    if ($line -notmatch '^(\S+)\|(\d+)\|(\S+)$') { continue }
    $full = $Matches[1]
    $files += [pscustomobject]@{
        Full  = $full                                   # /app/uploads/images/...
        Url   = "/uploads" + $full.Substring($UploadRoot.Length)   # /uploads/images/...
        Size  = [int64]$Matches[2]
        Date  = $Matches[3]
    }
}
if ($files.Count -eq 0) { throw "没有枚举到任何文件，检查容器名是否为空容器：$UserContainer" }
Write-Host ("共 {0} 个文件，合计 {1:N2} MB" -f $files.Count, (($files | Measure-Object Size -Sum).Sum / 1MB))

Write-Host "== 2/5 收集引用集合（5 处） ==" -ForegroundColor Cyan
$refs = New-Object 'System.Collections.Generic.HashSet[string]'
$srcCount = @{ avatar = 0; cover = 0; content = 0; comment = 0; guestbook = 0 }

# 1) 当前头像
foreach ($v in (Invoke-Psql "user_db" "SELECT avatar_url FROM users WHERE avatar_url IS NOT NULL AND avatar_url <> ''")) {
    foreach ($p in (Get-UploadPaths $v)) { if ($refs.Add($p)) { $srcCount.avatar++ } }
}
# 2) 文章封面（所有状态）
foreach ($v in (Invoke-Psql "article_db" "SELECT cover_image FROM articles WHERE cover_image IS NOT NULL AND cover_image <> ''")) {
    foreach ($p in (Get-UploadPaths $v)) { if ($refs.Add($p)) { $srcCount.cover++ } }
}
# 3) 正文内嵌图
foreach ($v in (Invoke-Psql "article_db" "SELECT content FROM articles WHERE content LIKE '%/uploads/%'")) {
    foreach ($p in (Get-UploadPaths $v)) { if ($refs.Add($p)) { $srcCount.content++ } }
}
# 4) 评论配图（含软删记录——软删的图仍算在用）
foreach ($v in (Invoke-Psql "interaction_db" "SELECT images FROM comments WHERE images LIKE '%/uploads/%'")) {
    foreach ($p in (Get-UploadPaths $v)) { if ($refs.Add($p)) { $srcCount.comment++ } }
}
# 5) 留言头像快照
foreach ($v in (Invoke-Psql "interaction_db" "SELECT avatar_url FROM guestbook WHERE avatar_url LIKE '%/uploads/%'")) {
    foreach ($p in (Get-UploadPaths $v)) { if ($refs.Add($p)) { $srcCount.guestbook++ } }
}
Write-Host ("引用总数 {0}（头像 {1} / 封面 {2} / 正文 {3} / 评论 {4} / 留言 {5}）" -f `
    $refs.Count, $srcCount.avatar, $srcCount.cover, $srcCount.content, $srcCount.comment, $srcCount.guestbook)

Write-Host "== 3/5 分类 ==" -ForegroundColor Cyan
# 当前头像白名单（用于判定历史头像）
$currentAvatars = New-Object 'System.Collections.Generic.HashSet[string]'
foreach ($v in (Invoke-Psql "user_db" "SELECT avatar_url FROM users WHERE avatar_url IS NOT NULL AND avatar_url <> ''")) {
    foreach ($p in (Get-UploadPaths $v)) { [void]$currentAvatars.Add($p) }
}

$inUse = @(); $avatarOrphans = @(); $toName = @()
foreach ($f in $files) {
    if ($refs.Contains($f.Url)) { $inUse += $f; continue }
    if ($f.Url -like "/uploads/avatars/*") {
        if ($currentAvatars.Contains($f.Url)) { $inUse += $f } else { $avatarOrphans += $f }
    } else {
        $toName += $f
    }
}

function Write-Table($rows, [string]$title) {
    Write-Host ""
    Write-Host ("-- {0}：{1} 个，{2:N2} MB" -f $title, $rows.Count, (($rows | Measure-Object Size -Sum).Sum / 1MB)) -ForegroundColor Yellow
    foreach ($r in $rows) {
        Write-Host ("   {0}  {1,9:N0} B  {2}  {3}" -f $r.Date, $r.Size, $r.Url.Substring(0, [Math]::Min(46, $r.Url.Length)), $r.Url)
    }
}

Write-Table $inUse        "在用（命中引用，永久保留）"
Write-Table $avatarOrphans "可自动删（历史头像，归属已不存在）"
Write-Table $toName       "待点名（无任何引用，但不自动删）"

Write-Host ""
Write-Host "== 4/5 选定目标 ==" -ForegroundColor Cyan
$targets = @()
switch ($Mode) {
    "report"  { Write-Host "report 模式：不删除任何文件。" -ForegroundColor Green }
    "avatars" { $targets = $avatarOrphans }
    "list" {
        if ([string]::IsNullOrWhiteSpace($File) -or -not (Test-Path $File)) {
            throw "list 模式必须提供 -File，且文件存在：$File"
        }
        $keys = @()
        foreach ($line in (Get-Content $File)) {
            $t = $line.Trim()
            if ($t -eq "" -or $t.StartsWith("#")) { continue }
            $keys += $t
        }
        foreach ($f in ($toName + $avatarOrphans)) {
            $name = Split-Path $f.Url -Leaf
            foreach ($k in $keys) {
                if ($f.Url -eq $k -or $f.Full -eq $k -or $name.StartsWith($k)) { $targets += $f; break }
            }
        }
        Write-Host ("清单 {0} 行，匹配到 {1} 个文件" -f $keys.Count, $targets.Count)
    }
}

if ($targets.Count -eq 0) {
    Write-Host ""
    Write-Host "没有需要删除的文件。" -ForegroundColor Green
    Write-Host ("RESULT: mode={0} deleted=0 freed=0.00MB remaining={1}" -f $Mode, $files.Count)
    return
}

Write-Host ""
Write-Host ("待删除 {0} 个，{1:N2} MB：" -f $targets.Count, (($targets | Measure-Object Size -Sum).Sum / 1MB)) -ForegroundColor Yellow
foreach ($t in $targets) { Write-Host ("   {0,9:N0} B  {1}" -f $t.Size, $t.Url) }

if (-not $Force) {
    Write-Host ""
    Write-Host "演练模式：没有删除任何文件。确认无误后加 -Force 再跑一次。" -ForegroundColor Green
    Write-Host ("RESULT: mode={0} planned={1} plannedMB={2:N2} remaining={3}" -f $Mode, $targets.Count, (($targets | Measure-Object Size -Sum).Sum / 1MB), $files.Count)
    return
}

Write-Host "== 5/5 备份并删除 ==" -ForegroundColor Cyan
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$bak = Join-Path $BackupDir $stamp
New-Item -ItemType Directory -Force -Path $bak | Out-Null
$ok = 0
foreach ($t in $targets) {
    $safe = ($t.Url.TrimStart('/') -replace '/', '__')
    docker cp "${UserContainer}:$($t.Full)" (Join-Path $bak $safe) | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "备份失败：$($t.Full)" }
    docker exec $UserContainer rm -f $t.Full | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "删除失败：$($t.Full)" }
    $ok++
}
Write-Host ("已备份到 {0}（{1} 个文件）" -f $bak, (Get-ChildItem $bak -File).Count)

$after = @(docker exec $UserContainer find $UploadRoot -type f 2>&1)
$afterCount = ($after | Where-Object { $_ -match '^/app/uploads/' } | Measure-Object).Count
Write-Host ""
Write-Host ("删除完成：{0} 个，剩余 {1} 个（原 {2} 个）" -f $ok, $afterCount, $files.Count) -ForegroundColor Green
Write-Host ("RESULT: mode={0} deleted={1} freed={2:N2}MB remaining={3}" -f $Mode, $ok, (($targets | Measure-Object Size -Sum).Sum / 1MB), $afterCount)
