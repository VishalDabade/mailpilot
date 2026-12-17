package com.mailpilot.identity.account.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PasswordResetRepository extends JpaRepository<PasswordReset, UUID> {

    Optional<PasswordReset> findByTokenHash(String tokenHash);

    List<PasswordReset> findAllByUserIdAndUsedAtIsNullAndRevokedAtIsNull(UUID userId);

    /** Throttle: was a link issued for this user since {@code since}? */
    boolean existsByUserIdAndCreatedAtAfter(UUID userId, Instant since);
}
