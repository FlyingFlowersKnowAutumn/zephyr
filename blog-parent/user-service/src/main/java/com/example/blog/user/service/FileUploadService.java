package com.example.blog.user.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

@Slf4j
@Service
public class FileUploadService {

    @Value("${file.upload.path:uploads}")
    private String uploadPath;

    @Value("${file.upload.base-url:/uploads}")
    private String baseUrl;

    public String uploadAvatar(MultipartFile file) throws IOException {
        validateFile(file);

        String extension = getFileExtension(file.getOriginalFilename());
        String fileName = UUID.randomUUID().toString() + extension;
        
        String dateDir = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
        Path uploadDir = Paths.get(uploadPath, "avatars", dateDir);
        Files.createDirectories(uploadDir);
        
        Path filePath = uploadDir.resolve(fileName);
        Files.copy(file.getInputStream(), filePath);
        
        String url = baseUrl + "/avatars/" + dateDir + "/" + fileName;
        log.info("Avatar uploaded: {}", url);
        
        return url;
    }

    public String uploadImage(MultipartFile file) throws IOException {
        validateFile(file);

        String extension = getFileExtension(file.getOriginalFilename());
        String fileName = UUID.randomUUID().toString() + extension;

        String dateDir = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
        Path uploadDir = Paths.get(uploadPath, "images", dateDir);
        Files.createDirectories(uploadDir);

        Path filePath = uploadDir.resolve(fileName);
        Files.copy(file.getInputStream(), filePath);

        String url = baseUrl + "/images/" + dateDir + "/" + fileName;
        log.info("Image uploaded: {}", url);

        return url;
    }

    public void deleteOldAvatar(String avatarUrl) {
        deleteUploadedFile(avatarUrl);
    }

    /**
     * 删除一个已上传的文件（头像、封面、正文图、评论图都用这个）。
     *
     * <p>只接受本服务自己生成的 {@code /uploads/...} 路径：其它前缀（外链、空白）直接忽略，
     * 规范化后必须仍在上传根目录内，防止 {@code ../../} 穿越。
     *
     * @return 真的删掉了返回 true；路径非法或文件不存在返回 false
     */
    public boolean deleteUploadedFile(String fileUrl) {
        if (fileUrl == null || !fileUrl.startsWith(baseUrl)) {
            return false;
        }
        try {
            Path root = Paths.get(uploadPath).toAbsolutePath().normalize();

            String relativePath = fileUrl.substring(baseUrl.length());
            // 去掉前导分隔符，否则 resolve 会把它当成绝对路径
            String cleaned = relativePath.replaceFirst("^[/\\\\]+", "");
            Path target = root.resolve(cleaned).normalize();

            // 关键校验：规范化之后必须仍在上传根目录内，防止 ../../ 穿越
            if (!target.startsWith(root)) {
                log.warn("Blocked path traversal attempt on file delete: {}", fileUrl);
                return false;
            }

            boolean deleted = Files.deleteIfExists(target);
            if (deleted) {
                log.info("Uploaded file deleted: {}", fileUrl);
            }
            return deleted;
        } catch (IOException e) {
            log.warn("Failed to delete uploaded file: {}", fileUrl, e);
            return false;
        }
    }

    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("文件不能为空");
        }
        
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || !originalFilename.contains(".")) {
            throw new IllegalArgumentException("无效的文件名");
        }
        
        String extension = getFileExtension(originalFilename).toLowerCase();
        if (!extension.matches("\\.(jpg|jpeg|png|gif|webp)")) {
            throw new IllegalArgumentException("只支持 jpg、jpeg、png、gif、webp 格式的图片");
        }
        
        if (file.getSize() > 5 * 1024 * 1024) {
            throw new IllegalArgumentException("图片大小不能超过 5MB");
        }
    }

    private String getFileExtension(String filename) {
        if (filename == null) {
            return "";
        }
        int lastDotIndex = filename.lastIndexOf('.');
        if (lastDotIndex == -1) {
            return "";
        }
        return filename.substring(lastDotIndex);
    }
}
