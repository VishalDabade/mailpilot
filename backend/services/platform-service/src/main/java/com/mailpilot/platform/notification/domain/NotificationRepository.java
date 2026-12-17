package com.mailpilot.platform.notification.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    boolean existsByRequestIdAndUserId(UUID requestId, UUID userId);

    Optional<Notification> findByIdAndUserId(UUID id, UUID userId);

    /** Newest first, older than {@code before} (ids are time-ordered UUIDv7). */
    @Query(
            """
            select n from Notification n
            where n.userId = :userId and n.id < :before and (:unreadOnly = false or n.readAt is null)
            order by n.id desc
            """)
    List<Notification> page(
            @Param("userId") UUID userId,
            @Param("before") UUID before,
            @Param("unreadOnly") boolean unreadOnly,
            Limit limit);

    long countByUserIdAndReadAtIsNull(UUID userId);

    @Modifying
    @Query("update Notification n set n.readAt = :now where n.userId = :userId and n.readAt is null")
    int markAllRead(@Param("userId") UUID userId, @Param("now") Instant now);

    @Modifying
    @Query(
            "delete from Notification n where (n.readAt is not null and n.readAt < :readBefore) or n.createdAt < :before")
    int deleteOld(@Param("readBefore") Instant readBefore, @Param("before") Instant before);
}
