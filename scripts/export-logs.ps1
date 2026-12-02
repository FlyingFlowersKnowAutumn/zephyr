<#
.SYNOPSIS
    导出「异常与失败」的日志到本地目录，关机前跑一次即可。

.DESCRIPTION
    背景：日志原本只在容器里，容器一重建（docker compose up / 改配置 / 重启）就全丢。
    这个脚本把日志按「增量」方式落到磁盘，并且**只保留不正常的记录**：

      保留（异常 / 失败）
        * 所有 5xx —— 服务端错误
        * 所有 4xx —— 401/403/404/405/413/429 等，含限流与被拒
        * 探测路径**没有返回 404** 的请求 —— 说明 nginx 的拦截规则没生效，必须看
        * Java 服务日志里的 WARN / ERROR / Exception

      丢弃（正常，不导出）
        * 2xx / 3xx —— 正常的页面访问、静态资源、接口调用
        * 探测路径的 404 —— 每天几百条 /.env、.git/config、*.php 之类的全网扫描，
          已经确认被 nginx 的 return 404 挡住，属于例行噪音

.PARAMETER OutDir
    导出目录，默认 E:\blog\log\访问日志

.PARAMETER All
    忽略增量状态，把容器当前所有日志都过一遍。

.PARAMETER StopContainers
    导出完成后执行 docker compose stop，适合"关机前"一键使用。

.PARAMETER DryRun
    只统计不写盘，用来确认现在确实没有异常（输出全 0 就是没有）。

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File scripts\export-logs.ps1

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File scripts\export-logs.ps1 -StopContainers

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File scripts\export-logs.ps1 -All

.NOTES
    增量状态保存在 <OutDir>\.state.json，记录每个容器上次导出到的时间戳。
#>
[CmdletBinding()]
param(
    [string]$OutDir = 'E:\blog\log\访问日志',
    [switch]$All,
    [switch]$StopContainers,
    [switch]$DryRun
)

# docker logs 的 stderr 里含 nginx error_log 文本，保持默认的 Continue，避免被当成致命错误中断
$ErrorActionPreference = 'Continue'

# 要导出的容器：nginx 是访问日志，其余四个是业务日志
$Targets = @(
    @{ Container = 'blog-nginx';         File = 'nginx';        Kind = 'access' },
    @{ Container = 'blog-gateway';       File = 'gateway';      Kind = 'app'    },
    @{ Container = 'blog-user';          File = 'user';         Kind = 'app'    },
    @{ Container = 'blog-article';       File = 'article';      Kind = 'app'    },
    @{ Container = 'blog-interaction';   File = 'interaction';  Kind = 'app'    }
)

# nginx 访问日志（对应 nginx.conf 里的 log_format blog）
$AccessRe = '^(?<ip>\S+) - \[(?<t>[^\]]+)\] "(?<req>[^"]*)" (?<status>\d{3}) (?<bytes>\S+) "(?<ref>[^"]*)" "(?<ua>[^"]*)" rt=(?<rt>\S+) ur=(?<ur>\S+) trace=(?<trace>\S+)\s*$'

# 与 nginx.conf 里那三条 location ~* 保持一致
$ProbeRe = '(?i)/\.(env|git|svn|hg|ds_store|htaccess|htpasswd|aws|ssh|npmrc|dockercfg)|/docker-compose\.ya?ml|/dockerfile|settings\.php|/wp-|xmlrpc|phpmyadmin|/pma|redmine|actuator|swagger|adminer|/\.github|\.gitlab-ci|\.(php|asp|aspx|jsp|cgi|sql|bak|old|swp|ini|log|conf|sh|yml|yaml)(\?|$)'

# 应用日志里已知的无害告警，属于启动噪音，不算异常
$AppIgnoreRe = '(?i)(BeanPostProcessorChecker|open-in-view is enabled by default|DeferringLoadBalancer|is not eligible for getting processed|LoadBalancerCaffeineWarnLogger|out of date data received|com\.alibaba\.nacos\.client\.naming|HttpClientBeanHolder|NotifyCenter|org\.hibernate\.orm\.deprecation)'
$AppKeepRe = '(?i)(\bERROR\b|\bWARN\b|Exception|Caused by:)'

function Ensure-Dir([string]$Path) {
    if (-not (Test-Path -LiteralPath $Path)) {
        New-Item -ItemType Directory -Force -Path $Path | Out-Null
    }
}

function Read-State([string]$Path) {
    if (Test-Path -LiteralPath $Path) {
        try { return (Get-Content -LiteralPath $Path -Raw -Encoding UTF8 | ConvertFrom-Json) } catch { return $null }
    }
    return $null
}

function Test-ContainerRunning([string]$Name) {
    $out = & docker ps --filter "name=$Name" --format '{{.Names}}' 2>$null
    return ($out -join '') -match [regex]::Escape($Name)
}

Ensure-Dir -Path $OutDir
$StatePath = Join-Path $OutDir '.state.json'
$state = Read-State -Path $StatePath
if ($null -eq $state) { $state = [pscustomobject]@{} }

$stamp = Get-Date -Format 'yyyy-MM-dd HH:mm:ss'
$month = Get-Date -Format 'yyyy-MM'

Write-Host ''
Write-Host "=== 导出异常日志  $stamp ===" -ForegroundColor Cyan
Write-Host "输出目录: $OutDir    （只保留 4xx / 5xx / 拦截失效 / WARN / ERROR）"
Write-Host ''

$grand = 0

foreach ($t in $Targets) {
    $name = $t.Container
    if (-not (Test-ContainerRunning -Name $name)) {
        Write-Host ("  {0,-18} 未运行，跳过" -f $name) -ForegroundColor DarkYellow
        continue
    }

    $last = $null
    if (-not $All -and $state.PSObject.Properties.Name -contains $name) { $last = $state.$name }

    $logArgs = @('logs', '--timestamps')
    if ($last) { $logArgs += "--since=$last" }
    $logArgs += $name
    $raw = & docker @logArgs 2>&1 | ForEach-Object { [string]$_ }

    $kept = New-Object System.Collections.Generic.List[string]
    $droppedProbe = 0
    $droppedNormal = 0
    $maxTs = $last

    foreach ($line in $raw) {
        if (-not $line) { continue }
        # docker --timestamps 前缀：2026-12-02T04:30:56.123456789Z
        $ts = $null
        $body = $line
        $m0 = [regex]::Match($line, '^(?<ts>\d{4}-\d{2}-\d{2}T[\d:.]+Z)\s(?<rest>.*)$')
        if ($m0.Success) { $ts = $m0.Groups['ts'].Value; $body = $m0.Groups['rest'].Value }

        # 增量：跳过上次已导出的行（避免 --since 的秒级边界重复）
        if ($last -and $ts -and [string]::CompareOrdinal($ts, $last) -le 0) { continue }
        if ($ts -and (-not $maxTs -or [string]::CompareOrdinal($ts, $maxTs) -gt 0)) { $maxTs = $ts }

        if ($t.Kind -eq 'access') {
            $m = [regex]::Match($body, $AccessRe)
            if ($m.Success) {
                $status = [int]$m.Groups['status'].Value
                $req = $m.Groups['req'].Value
                $path = ($req -split ' ')[1]
                if (-not $path) { $path = '/' }
                $isProbe = $path -match $ProbeRe

                # 1) 例行扫描噪音：探测路径被正常拦住（404）→ 不导出
                if ($status -eq 404 -and $isProbe) { $droppedProbe++; continue }
                # 2) 正常请求（2xx / 3xx）→ 不导出
                #    注意顺序：探测路径若返回 200/403/500，会被上面那条放过而落进这里，
                #    但它的 status >= 400，所以仍然保留 —— 这正是「拦截失效」要抓的。
                if ($status -lt 400) { $droppedNormal++; continue }

                $kept.Add($line)
                continue
            }
            # 非访问日志行（启动信息、error_log 之类）：只在像报错时保留
            if ($body -match '(?i)(emerg|alert|crit|error|warn)') { $kept.Add($line) }
            continue
        }
        else {
            if ($body -match $AppKeepRe -and $body -notmatch $AppIgnoreRe) { $kept.Add($line) }
        }
    }

    $file = Join-Path $OutDir ("{0}-{1}.log" -f $t.File, $month)
    $n = $kept.Count
    $grand += $n

    if ($DryRun) {
        Write-Host ("  {0,-18} 读 {1,6} 行 → 异常 {2,4} 条（正常丢弃 {3,6}，扫描 404 丢弃 {4,5}）" -f `
            $name, $raw.Count, $n, $droppedNormal, $droppedProbe) -ForegroundColor Yellow
    }
    else {
        if ($n -gt 0) {
            $enc = New-Object System.Text.UTF8Encoding($false)
            $sw = New-Object System.IO.StreamWriter($file, $true, $enc)
            try {
                $header = "# ==== {0} 异常导出 {1} 行  ({2}) ====" -f $name, $n, $stamp
                $sw.WriteLine($header)
                foreach ($k in $kept) { $sw.WriteLine($k) }
            }
            finally { $sw.Close() }
        }
        Write-Host ("  {0,-18} 异常 {1,4} 条 → {2}（正常丢弃 {3}，扫描 404 丢弃 {4}）" -f `
            $name, $n, (Split-Path $file -Leaf), $droppedNormal, $droppedProbe)
        if ($maxTs) { $state | Add-Member -NotePropertyName $name -NotePropertyValue $maxTs -Force }
    }
}

if (-not $DryRun) {
    $state | ConvertTo-Json -Depth 3 | Set-Content -LiteralPath $StatePath -Encoding UTF8
    Write-Host ''
    if ($grand -eq 0) {
        Write-Host '本次没有任何异常记录 —— 全绿。' -ForegroundColor Green
    }
    else {
        Write-Host ("本次共 {0} 条异常，已写入 {1}" -f $grand, $OutDir) -ForegroundColor Yellow
    }
    Write-Host ("文件名格式：<服务>-{0}.log，同一个月追加到同一个文件" -f $month)

    # 顺手压一下 60 天前的文件，避免目录无限增长
    $old = Get-ChildItem -LiteralPath $OutDir -Filter '*.log' -File |
           Where-Object { $_.LastWriteTime -lt (Get-Date).AddDays(-60) }
    foreach ($f in $old) {
        Compress-Archive -LiteralPath $f.FullName -DestinationPath ($f.FullName + '.zip') -Force
        Remove-Item -LiteralPath $f.FullName -Force
        Write-Host ("  已压缩旧日志: {0}" -f $f.Name) -ForegroundColor DarkGray
    }
}

if ($StopContainers) {
    $root = Split-Path $PSScriptRoot -Parent
    Write-Host ''
    Write-Host '=== 停止容器 ===' -ForegroundColor Cyan
    Push-Location $root
    try { & docker compose stop } finally { Pop-Location }
}

Write-Host ''
