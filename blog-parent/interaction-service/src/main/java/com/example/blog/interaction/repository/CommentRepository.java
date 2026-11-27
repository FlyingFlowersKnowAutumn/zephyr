package com.example.blog.interaction.repository;

import com.example.blog.interaction.entity.Comment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface CommentRepository extends JpaRepository<Comment, UUID> {

    @Query("SELECT c FROM Comment c WHERE c.articleId = :articleId AND c.parentId IS NULL AND c.deletedAt IS NULL ORDER BY c.createdAt DESC")
    Page<Comment> findTopLevelByArticleId(@Param("articleId") UUID articleId, Pageable pageable);

    @Query("SELECT c FROM Comment c WHERE c.parentId = :parentId AND c.deletedAt IS NULL ORDER BY c.createdAt ASC")
    List<Comment> findRepliesByParentId(@Param("parentId") UUID parentId);

    @Query("SELECT COUNT(c) FROM Comment c WHERE c.articleId = :articleId AND c.deletedAt IS NULL")
    long countByArticleIdAndDeletedAtIsNull(@Param("articleId") UUID articleId);

    @Query("SELECT c FROM Comment c WHERE c.userId = :userId AND c.deletedAt IS NULL ORDER BY c.createdAt DESC")
    Page<Comment> findByUserId(@Param("userId") UUID userId, Pageable pageable);

    @Query("SELECT c FROM Comment c WHERE c.userId = :userId AND c.deletedAt IS NULL ORDER BY c.createdAt DESC")
    List<Comment> findByUserIdAll(@Param("userId") UUID userId);

    @Query("SELECT c FROM Comment c WHERE c.deletedAt IS NULL ORDER BY c.createdAt DESC")
    Page<Comment> findAllNotDeleted(Pageable pageable);

    /**
     * 物理删除某篇文章下的全部评论（含回复、含软删）。
     * comments.article_id 是 not null，回复行也带同一个 article_id，所以一条即可清干净。
     */
    @Modifying
    @Query("DELETE FROM Comment c WHERE c.articleId = :articleId")
    int deleteByArticleId(@Param("articleId") UUID articleId);

    /** 取该文章下所有评论的 images 原始值（可能是裸路径或 JSON 数组），用于删文章时回收图片。 */
    @Query("SELECT c.images FROM Comment c WHERE c.articleId = :articleId AND c.images IS NOT NULL AND c.images <> ''")
    List<String> findImageFieldsByArticleId(@Param("articleId") UUID articleId);
}
