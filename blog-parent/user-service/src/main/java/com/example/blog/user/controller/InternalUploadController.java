package com.example.blog.user.controller;

import com.example.blog.common.Result;
import com.example.blog.user.service.FileUploadService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 供其它微服务内部调用的文件删除接口（不对外）。
 *
 * <p>为什么由 user-service 执行删除：`uploads_data` 卷只挂给了本服务，其它服务看不到这些文件。
 * 由「写文件的服务」负责删文件，职责也最清晰。
 *
 * <p>安全性来自网关：api-gateway 只转发 /api/v1/users/**、/api/v1/auth/** 等前缀，
 * <b>/api/v1/internal/** 不在任何路由规则里</b>，外部访问会 404；本服务也没有发布宿主机端口。
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/internal")
@RequiredArgsConstructor
public class InternalUploadController {

    private final FileUploadService fileUploadService;

    /**
     * 删除一个已上传的文件。
     *
     * <p>调用方必须自己先确认「这个文件不再被任何地方引用」——这里只做路径合法性校验，不做引用检查。
     */
    @DeleteMapping("/uploads")
    public Result<Map<String, Object>> deleteUpload(@RequestParam("url") String url) {
        boolean deleted = fileUploadService.deleteUploadedFile(url);
        return Result.success(Map.of("url", url, "deleted", deleted));
    }
}
