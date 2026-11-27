package com.example.blog.interaction.service;

import com.example.blog.interaction.repository.CommentRepository;
import com.example.blog.interaction.repository.FavoriteRepository;
import com.example.blog.interaction.repository.GuestbookRepository;
import com.example.blog.interaction.repository.ReactionRepository;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 文章被删除时，清理所有「属于这篇文章」的互动数据。
 *
 * <p>为什么必须显式删：interaction_db 与 article_db 是两个库，**没有任何外键**指向 articles，
 * 所以 delete 文章行不会连带清掉评论 / 点赞 / 收藏。不清理的话它们会永久留在这张表里，
 * 成为指向不存在文章的孤儿数据。
 *
 * <p>同时把评论里引用的图片路径收集出来，交给 article-service 去回收文件
 * （文件只由 user-service 读写，interaction 不碰磁盘）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ArticleCascadeService {

    /** 从 comments.images 里抽 /uploads/... 路径；兼容裸路径与 JSON 数组两种存法。 */
    private static final Pattern UPLOAD_PATH = Pattern.compile("/uploads/[^\\s\"'<>,]+");

    private final CommentRepository commentRepository;
    private final ReactionRepository reactionRepository;
    private final FavoriteRepository favoriteRepository;
    private final GuestbookRepository guestbookRepository;

    /**
     * 删除某篇文章的全部互动数据。
     *
     * @return 各表删除条数 + 该文章评论里引用过的图片 URL（去重）
     */
    @Transactional
    public PurgeResult purgeByArticleId(UUID articleId) {
        List<String> imageFields = commentRepository.findImageFieldsByArticleId(articleId);

        int comments = commentRepository.deleteByArticleId(articleId);
        int reactions = reactionRepository.deleteByArticleId(articleId);
        int favorites = favoriteRepository.deleteByArticleId(articleId);

        Set<String> images = new LinkedHashSet<>();
        for (String raw : imageFields) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            Matcher m = UPLOAD_PATH.matcher(raw);
            while (m.find()) {
                images.add(m.group());
            }
        }

        log.info("Article interactions purged: articleId={}, comments={}, reactions={}, favorites={}, images={}",
                articleId, comments, reactions, favorites, images.size());

        return PurgeResult.builder()
                .articleId(articleId.toString())
                .deletedComments(comments)
                .deletedReactions(reactions)
                .deletedFavorites(favorites)
                .images(new ArrayList<>(images))
                .build();
    }

    /**
     * 把某用户的留言头像快照刷成当前头像（换头像后调用，见 GuestbookRepository 的注释）。
     */
    @Transactional
    public int syncAvatarSnapshot(UUID userId, String avatarUrl) {
        if (avatarUrl == null || avatarUrl.isBlank()) {
            return 0;
        }
        int rows = guestbookRepository.updateAvatarUrlByUserId(userId, avatarUrl);
        log.info("Guestbook avatar snapshot refreshed: userId={}, rows={}", userId, rows);
        return rows;
    }

    @Data
    @Builder
    public static class PurgeResult {
        private String articleId;
        private int deletedComments;
        private int deletedReactions;
        private int deletedFavorites;
        private List<String> images;
    }
}
