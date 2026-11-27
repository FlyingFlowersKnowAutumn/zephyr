package com.example.blog.user.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.Map;
import java.util.UUID;

/**
 * 调用 interaction-service 的内部接口（走容器内部服务名，不经过网关）。
 *
 * <p>目前只有一个用途：用户换头像后，把他留言板上所有留言的头像快照刷成新头像。
 * 不刷的话，旧快照会指向已经被删除的旧头像文件（换头像时 deleteOldAvatar 会删掉旧文件）。
 *
 * <p>刻意做成「尽力而为」：失败只记 warn，不影响换头像本身 —— 快照只是留言板拉不到
 * 用户资料时的兜底，前端还会优先显示实时头像。
 */
@Slf4j
@Component
public class InteractionInternalClient {

    private final RestTemplate restTemplate;

    public InteractionInternalClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(3000);
        this.restTemplate = new RestTemplate(factory);
    }

    @Value("${interaction.service.url:http://interaction-service:8003/api/v1/internal}")
    private String internalBaseUrl;

    /**
     * 刷新某用户所有留言的头像快照。
     *
     * @param userId    用户 id
     * @param avatarUrl 该用户当前的头像地址（/uploads/avatars/...）
     */
    public void syncAvatarSnapshot(UUID userId, String avatarUrl) {
        if (userId == null || avatarUrl == null || avatarUrl.isBlank()) {
            return;
        }
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            HttpEntity<Map<String, String>> entity =
                    new HttpEntity<>(Map.of("avatarUrl", avatarUrl), headers);
            restTemplate.put(internalBaseUrl + "/users/" + userId + "/avatar-snapshot", entity);
        } catch (Exception e) {
            log.warn("Failed to refresh guestbook avatar snapshot for user {}: {}", userId, e.getMessage());
        }
    }
}
