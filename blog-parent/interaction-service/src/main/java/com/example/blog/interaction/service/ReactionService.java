package com.example.blog.interaction.service;

import com.example.blog.common.dto.ReactionResponseDTO;
import com.example.blog.common.dto.UserArticleDTO;
import com.example.blog.interaction.client.ArticleClient;
import com.example.blog.interaction.client.ArticleStatsClient;
import com.example.blog.interaction.entity.Reaction;
import com.example.blog.interaction.repository.ReactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReactionService {

    private final ReactionRepository reactionRepository;
    private final ArticleStatsClient articleStatsClient;
    private final ArticleClient articleClient;

    /**
     * 幂等地设置点赞状态：把「这个用户对这篇文章的点赞」设为 {@code liked}，重复调用结果不变。
     *
     * <p>以前是 toggle，调两次等于没调，网络重试或双击就会翻转；
     * 现在由调用方（POST / DELETE）明确表达目标状态，语义是「确保是 / 确保不是」。
     *
     * @param liked true=确保已点赞，false=确保未点赞
     */
    @Transactional
    public ReactionResponseDTO setReaction(String articleId, String userId, boolean liked) {
        UUID articleUuid = UUID.fromString(articleId);
        UUID userUuid = UUID.fromString(userId);

        if (liked) {
            // 已存在时数据库会跳过，不抛异常；不依赖应用层判断，并发下同样安全
            reactionRepository.insertIfAbsent(userUuid, articleUuid);
        } else {
            reactionRepository.deleteByUserIdAndArticleId(userUuid, articleUuid);
        }

        // 以数据库真实状态为准，不假设上面的写操作一定改变了什么
        boolean current = reactionRepository.existsByUserIdAndArticleId(userUuid, articleUuid);
        long count = reactionRepository.countByArticleId(articleUuid);
        articleStatsClient.syncLikeCount(articleId, count);
        log.info("Reaction set: articleId={}, userId={}, liked={}, total={}", articleId, userId, current, count);
        return ReactionResponseDTO.builder().liked(current).likeCount(count).build();
    }

    @Transactional(readOnly = true)
    public ReactionResponseDTO getReactionStatus(String articleId, String userId) {
        UUID articleUuid = UUID.fromString(articleId);
        boolean liked;
        long likeCount;
        if (userId != null) {
            UUID userUuid = UUID.fromString(userId);
            liked = reactionRepository.existsByUserIdAndArticleId(userUuid, articleUuid);
        } else {
            liked = false;
        }
        likeCount = reactionRepository.countByArticleId(articleUuid);
        return ReactionResponseDTO.builder().liked(liked).likeCount(likeCount).build();
    }

    @Transactional(readOnly = true)
    public java.util.List<UserArticleDTO> getUserReactions(String userId) {
        UUID userUuid = UUID.fromString(userId);
        List<Reaction> reactions = reactionRepository.findByUserIdOrderByCreatedAtDesc(userUuid);
        
        return reactions.stream().map(reaction -> {
            UserArticleDTO dto = UserArticleDTO.builder()
                    .id(reaction.getId().toString())
                    .articleId(reaction.getArticleId().toString())
                    .createdAt(reaction.getCreatedAt().toString())
                    .build();
            
            try {
                ArticleClient.ArticleInfo articleInfo = articleClient.getArticleInfo(reaction.getArticleId().toString());
                if (articleInfo != null) {
                    dto.setArticleTitle(articleInfo.getTitle());
                    dto.setArticleSlug(articleInfo.getSlug());
                }
            } catch (Exception e) {
                log.warn("Failed to get article info for reaction {}: {}", reaction.getId(), e.getMessage());
            }
            
            return dto;
        }).collect(java.util.stream.Collectors.toList());
    }

    @Transactional(readOnly = true)
    public long countUserReactions(String userId) {
        UUID userUuid = UUID.fromString(userId);
        return reactionRepository.countByUserId(userUuid);
    }
}
