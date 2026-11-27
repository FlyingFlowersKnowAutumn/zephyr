package com.example.blog.article.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 调用 user-service 的内部接口删除上传文件。
 *
 * <p>为什么让 user-service 删：`uploads_data` 卷只挂给了它，article-service 看不到这些文件。
 * 规则是「谁写文件谁删文件」。
 *
 * <p>调用方必须先确认这个文件已经没有任何地方引用（见 ArticleService 里的引用校验），
 * 这里只负责发请求。
 */
@Slf4j
@Component
public class UserFileClient {

    private final RestTemplate restTemplate;

    public UserFileClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(3000);
        this.restTemplate = new RestTemplate(factory);
    }

    @Value("${user.service.url:http://user-service:8002/api/v1/internal}")
    private String internalBaseUrl;

    /**
     * 删除一个已上传的文件。
     *
     * @return 真的删掉了返回 true
     */
    public boolean deleteUploadedFile(String fileUrl) {
        if (fileUrl == null || fileUrl.isBlank()) {
            return false;
        }
        try {
            String target = UriComponentsBuilder.fromHttpUrl(internalBaseUrl + "/uploads")
                    .queryParam("url", fileUrl)
                    .encode()
                    .toUriString();
            restTemplate.exchange(target, HttpMethod.DELETE, null, Void.class);
            log.info("Uploaded file delete requested: {}", fileUrl);
            return true;
        } catch (Exception e) {
            log.warn("Failed to delete uploaded file {}: {}", fileUrl, e.getMessage());
            return false;
        }
    }
}
