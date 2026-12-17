package com.mailpilot.identity.account.domain;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface SignInEventRepository extends JpaRepository<SignInEvent, UUID> {

    Page<SignInEvent> findByUserId(UUID userId, Pageable page);

    long countByUserIdAndOutcomeInAndOccurredAtAfter(
            UUID userId, java.util.Collection<SignInEvent.Outcome> outcomes, Instant since);

    @Modifying
    @Query("delete from SignInEvent e where e.occurredAt < :before")
    int deleteOlderThan(Instant before);
}
