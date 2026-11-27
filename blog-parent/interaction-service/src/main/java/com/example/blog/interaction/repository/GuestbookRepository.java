package com.example.blog.interaction.repository;

import com.example.blog.interaction.entity.Guestbook;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface GuestbookRepository extends JpaRepository<Guestbook, UUID> {

    @Query("SELECT g FROM Guestbook g WHERE g.deletedAt IS NULL AND g.status = 'approved' ORDER BY g.createdAt DESC")
    Page<Guestbook> findAllApproved(Pageable pageable);

    @Query("SELECT g FROM Guestbook g WHERE g.deletedAt IS NULL ORDER BY g.createdAt DESC")
    Page<Guestbook> findAllNotDeleted(Pageable pageable);

    long countByDeletedAtIsNullAndStatus(String status);

    @Query("SELECT g FROM Guestbook g WHERE g.userId = :userId AND g.deletedAt IS NULL ORDER BY g.createdAt DESC")
    Page<Guestbook> findByUserId(@Param("userId") UUID userId, Pageable pageable);

    /**
     * 把某用户所有留言的头像快照刷成他当前的头像。
     *
     * <p>为什么需要：留言板显示时优先用 user-service 拉到的当前头像，快照只是兜底；
     * 但换头像时旧文件会被删除，快照就会指向一个已经不存在的文件（兜底破图）。
     * 换头像后调一次这里，快照就能一直跟随当前头像。
     *
     * @return 影响的留言条数
     */
    @Modifying
    @Query("UPDATE Guestbook g SET g.avatarUrl = :avatarUrl WHERE g.userId = :userId")
    int updateAvatarUrlByUserId(@Param("userId") UUID userId, @Param("avatarUrl") String avatarUrl);
}
