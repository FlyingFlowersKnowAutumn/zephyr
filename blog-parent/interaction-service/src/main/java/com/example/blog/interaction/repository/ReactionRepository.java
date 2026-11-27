package com.example.blog.interaction.repository;

import com.example.blog.interaction.entity.Reaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReactionRepository extends JpaRepository<Reaction, UUID> {

    /**
     * 确保 (user_id, article_id) 这一行存在；已存在则什么都不做，也不抛异常。
     *
     * <p>用 ON CONFLICT DO NOTHING 而不是「查一下再插入」或「catch 唯一键异常」：
     * 前者是 check-then-act 竞态，后者会让 PostgreSQL 事务进入 aborted 状态
     * （后续任何 SQL 都会失败）。只有让数据库自己跳过冲突才是并发安全的。
     *
     * <p>依赖 idx_reactions_unique (user_id, article_id)。
     */
    @Modifying
    @Query(value = "INSERT INTO reactions(user_id, article_id) VALUES (:userId, :articleId) "
                 + "ON CONFLICT (user_id, article_id) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(@Param("userId") UUID userId, @Param("articleId") UUID articleId);

    @Modifying
    @Query("DELETE FROM Reaction r WHERE r.userId = :userId AND r.articleId = :articleId")
    int deleteByUserIdAndArticleId(@Param("userId") UUID userId, @Param("articleId") UUID articleId);

    @Query("SELECT r FROM Reaction r WHERE r.userId = :userId AND r.articleId = :articleId")
    Optional<Reaction> findByUserIdAndArticleId(@Param("userId") UUID userId, @Param("articleId") UUID articleId);

    @Query("SELECT COUNT(r) FROM Reaction r WHERE r.articleId = :articleId")
    long countByArticleId(@Param("articleId") UUID articleId);

    @Query("SELECT COUNT(r) > 0 FROM Reaction r WHERE r.userId = :userId AND r.articleId = :articleId")
    boolean existsByUserIdAndArticleId(@Param("userId") UUID userId, @Param("articleId") UUID articleId);

    @Query("SELECT r FROM Reaction r WHERE r.userId = :userId ORDER BY r.createdAt DESC")
    List<Reaction> findByUserIdOrderByCreatedAtDesc(@Param("userId") UUID userId);

    @Query("SELECT COUNT(r) FROM Reaction r WHERE r.userId = :userId")
    long countByUserId(@Param("userId") UUID userId);

    /** 物理删除某篇文章的全部点赞记录（删文章时级联清理）。 */
    @Modifying
    @Query("DELETE FROM Reaction r WHERE r.articleId = :articleId")
    int deleteByArticleId(@Param("articleId") UUID articleId);
}
