package com.example.blog.interaction.repository;

import com.example.blog.interaction.entity.Favorite;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FavoriteRepository extends JpaRepository<Favorite, UUID> {

    /**
     * 确保 (user_id, article_id) 这一行存在；已存在则什么都不做，也不抛异常。
     *
     * <p>article_favorites.id 在迁移里没有 DEFAULT，所以这里显式给 gen_random_uuid()。
     * 依赖 uk_favorite_article_user (article_id, user_id)。
     */
    @Modifying
    @Query(value = "INSERT INTO article_favorites(id, user_id, article_id) "
                 + "VALUES (gen_random_uuid(), :userId, :articleId) "
                 + "ON CONFLICT (article_id, user_id) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(@Param("userId") UUID userId, @Param("articleId") UUID articleId);

    @Modifying
    @Query("DELETE FROM Favorite f WHERE f.userId = :userId AND f.articleId = :articleId")
    int deleteByUserIdAndArticleId(@Param("userId") UUID userId, @Param("articleId") UUID articleId);

    @Query("SELECT f FROM Favorite f WHERE f.userId = :userId AND f.articleId = :articleId")
    Optional<Favorite> findByUserIdAndArticleId(@Param("userId") UUID userId, @Param("articleId") UUID articleId);

    @Query("SELECT COUNT(f) FROM Favorite f WHERE f.articleId = :articleId")
    long countByArticleId(@Param("articleId") UUID articleId);

    @Query("SELECT COUNT(f) > 0 FROM Favorite f WHERE f.userId = :userId AND f.articleId = :articleId")
    boolean existsByUserIdAndArticleId(@Param("userId") UUID userId, @Param("articleId") UUID articleId);

    @Query("SELECT f FROM Favorite f WHERE f.userId = :userId ORDER BY f.createdAt DESC")
    List<Favorite> findByUserIdOrderByCreatedAtDesc(@Param("userId") UUID userId);

    @Query("SELECT COUNT(f) FROM Favorite f WHERE f.userId = :userId")
    long countByUserId(@Param("userId") UUID userId);

    /** 物理删除某篇文章的全部收藏记录（删文章时级联清理）。 */
    @Modifying
    @Query("DELETE FROM Favorite f WHERE f.articleId = :articleId")
    int deleteByArticleId(@Param("articleId") UUID articleId);
}
