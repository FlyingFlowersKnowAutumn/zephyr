package com.example.blog.interaction.service;

import com.example.blog.common.dto.FavoriteResponseDTO;
import com.example.blog.common.dto.UserArticleDTO;
import com.example.blog.interaction.client.ArticleClient;
import com.example.blog.interaction.entity.Favorite;
import com.example.blog.interaction.repository.FavoriteRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class FavoriteService {

    private final FavoriteRepository favoriteRepository;
    private final ArticleClient articleClient;

    /**
     * 幂等地设置收藏状态：把「这个用户对这篇文章的收藏」设为 {@code favorited}，重复调用结果不变。
     *
     * @param favorited true=确保已收藏，false=确保未收藏
     */
    @Transactional
    public FavoriteResponseDTO setFavorite(String articleId, String userId, boolean favorited) {
        UUID articleUuid = UUID.fromString(articleId);
        UUID userUuid = UUID.fromString(userId);

        if (favorited) {
            favoriteRepository.insertIfAbsent(userUuid, articleUuid);
        } else {
            favoriteRepository.deleteByUserIdAndArticleId(userUuid, articleUuid);
        }

        boolean current = favoriteRepository.existsByUserIdAndArticleId(userUuid, articleUuid);
        long count = favoriteRepository.countByArticleId(articleUuid);
        log.info("Favorite set: articleId={}, userId={}, favorited={}, total={}", articleId, userId, current, count);
        return FavoriteResponseDTO.builder().favorited(current).favoriteCount(count).build();
    }

    @Transactional(readOnly = true)
    public FavoriteResponseDTO getFavoriteStatus(String articleId, String userId) {
        UUID articleUuid = UUID.fromString(articleId);
        boolean favorited;
        long favoriteCount;
        if (userId != null) {
            UUID userUuid = UUID.fromString(userId);
            favorited = favoriteRepository.existsByUserIdAndArticleId(userUuid, articleUuid);
        } else {
            favorited = false;
        }
        favoriteCount = favoriteRepository.countByArticleId(articleUuid);
        return FavoriteResponseDTO.builder().favorited(favorited).favoriteCount(favoriteCount).build();
    }

    @Transactional(readOnly = true)
    public java.util.List<UserArticleDTO> getUserFavorites(String userId) {
        UUID userUuid = UUID.fromString(userId);
        List<Favorite> favorites = favoriteRepository.findByUserIdOrderByCreatedAtDesc(userUuid);
        
        return favorites.stream().map(favorite -> {
            UserArticleDTO dto = UserArticleDTO.builder()
                    .id(favorite.getId().toString())
                    .articleId(favorite.getArticleId().toString())
                    .createdAt(favorite.getCreatedAt().toString())
                    .build();
            
            try {
                ArticleClient.ArticleInfo articleInfo = articleClient.getArticleInfo(favorite.getArticleId().toString());
                if (articleInfo != null) {
                    dto.setArticleTitle(articleInfo.getTitle());
                    dto.setArticleSlug(articleInfo.getSlug());
                }
            } catch (Exception e) {
                log.warn("Failed to get article info for favorite {}: {}", favorite.getId(), e.getMessage());
            }
            
            return dto;
        }).collect(java.util.stream.Collectors.toList());
    }

    @Transactional(readOnly = true)
    public long countUserFavorites(String userId) {
        UUID userUuid = UUID.fromString(userId);
        return favoriteRepository.countByUserId(userUuid);
    }
}
