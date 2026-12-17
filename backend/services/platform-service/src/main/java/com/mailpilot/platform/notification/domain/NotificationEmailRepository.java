package com.mailpilot.platform.notification.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationEmailRepository extends JpaRepository<NotificationEmail, UUID> {

    boolean existsByRequestIdAndUserId(UUID requestId, UUID userId);

    /**
     * Emails due now, locked for this transaction; rows another instance is sending are skipped, so
     * several instances never send the same email twice.
     */
    @Query(
            value =
                    """
                    select * from notification_email
                    where status = 'PENDING' and next_attempt_at <= :now
                    order by next_attempt_at
                    limit :max
                    for update skip locked
                    """,
            nativeQuery = true)
    List<NotificationEmail> lockDue(@Param("now") Instant now, @Param("max") int max);

    List<NotificationEmail> findAllByUserIdOrderByCreatedAt(UUID userId);

    @Modifying
    @Query("delete from NotificationEmail e where e.status <> 'PENDING' and e.createdAt < :before")
    int deleteFinishedBefore(@Param("before") Instant before);
}
