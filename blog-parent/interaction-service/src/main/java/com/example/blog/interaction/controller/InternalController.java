package com.example.blog.interaction.controller;

import com.example.blog.common.Result;
import com.example.blog.interaction.service.ArticleCascadeService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * 供其它微服务内部调用的接口（不对外）。
 *
 * <p>安全性来自网关：api-gateway 只转发 /api/v1/comments/**、/api/v1/guestbook/** 等具体前缀，
 * <b>/api/v1/internal/** 不在任何路由规则里</b>，外部通过域名访问会 404；而 interaction-service
 * 本身没有发布到宿主机端口。所以这里不需要额外的鉴权令牌。
 *
 * <p>切记不要把这几个路径加进网关白名单或路由。
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/internal")
@RequiredArgsConstructor
public class InternalController {

    private final ArticleCascadeService articleCascadeService;

    /**
     * 文章删除时调用：清掉这篇文章的评论（含回复）、点赞、收藏，并返回评论里用到的图片。
     */
    @DeleteMapping("/articles/{articleId}/interactions")
    public Result<ArticleCascadeService.PurgeResult> purgeArticleInteractions(@PathVariable UUID articleId) {
        return Result.success(articleCascadeService.purgeByArticleId(articleId));
    }

    /**
     * 用户换头像后调用：刷新他在留言板的头像快照，避免旧快照指向已删除的文件。
     */
    @PutMapping("/users/{userId}/avatar-snapshot")
    public Result<Map<String, Object>> syncAvatarSnapshot(@PathVariable UUID userId,
                                                          @RequestBody AvatarSnapshotRequest body) {
        int rows = articleCascadeService.syncAvatarSnapshot(userId, body == null ? null : body.getAvatarUrl());
        return Result.success(Map.of("userId", userId.toString(), "updatedRows", rows));
    }

    @Data
    public static class AvatarSnapshotRequest {
        private String avatarUrl;
    }
}
