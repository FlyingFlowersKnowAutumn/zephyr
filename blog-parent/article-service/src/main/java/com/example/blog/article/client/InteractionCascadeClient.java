package com.example.blog.article.client;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.List;

/**
 * 调用 interaction-service 的内部接口（走容器内部服务名，不经过网关）。
 *
 * <p>用途：文章被删除后，把属于它的评论、点赞、收藏一并清掉。
 * 两个库之间没有外键，不主动清理就会留下指向不存在文章的孤儿数据。
 *
 * <p>返回值里的 images 是这些评论里引用过的图片地址，交给调用方决定要不要回收文件。
 */
@Slf4j
@Component
public class InteractionCascadeClient {

    private final RestTemplate restTemplate;

    public InteractionCascadeClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(5000);
        this.restTemplate = new RestTemplate(factory);
    }

    @Value("${interaction.service.url:http://interaction-service:8003/api/v1/internal}")
    private String internalBaseUrl;

    /**
     * 删除某篇文章的全部互动数据。
     *
     * @return 这些评论里引用过的图片地址（去重）；调用失败返回空列表（不抛异常）
     */
    public List<String> purgeArticleInteractions(String articleId) {
        List<String> images = new ArrayList<>();
        try {
            ResponseEntity<JsonNode> response = restTemplate.exchange(
                    internalBaseUrl + "/articles/" + articleId + "/interactions",
                    HttpMethod.DELETE, null, JsonNode.class);

            JsonNode body = response.getBody();
            if (body == null) {
                log.warn("Purge interactions returned empty body for article {}", articleId);
                return images;
            }
            JsonNode data = body.path("data");
            JsonNode imageNodes = data.path("images");
            if (imageNodes.isArray()) {
                imageNodes.forEach(node -> {
                    String value = node.asText(null);
                    if (value != null && !value.isBlank()) {
                        images.add(value);
                    }
                });
            }
            log.info("Article interactions purged: articleId={}, comments={}, reactions={}, favorites={}, images={}",
                    articleId, data.path("deletedComments").asInt(), data.path("deletedReactions").asInt(),
                    data.path("deletedFavorites").asInt(), images.size());
        } catch (Exception e) {
            // 不致命：孤儿互动数据可以用对账脚本清掉，不能因此让删文章失败
            log.warn("Failed to purge interactions for article {}: {}", articleId, e.getMessage());
        }
        return images;
    }
}
