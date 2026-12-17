package com.mailpilot.delivery.provider.domain;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TestEmailRepository extends JpaRepository<TestEmail, UUID> {

    long countBySentByAndSentAtAfter(UUID sentBy, Instant after);
}
