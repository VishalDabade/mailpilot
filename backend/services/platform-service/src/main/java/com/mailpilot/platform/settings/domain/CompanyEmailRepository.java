package com.mailpilot.platform.settings.domain;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface CompanyEmailRepository extends JpaRepository<CompanyEmail, UUID> {

    /** The last test, without changing the version an edit form holds. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value = "update company_email set last_test_at = :at, last_test_ok = :ok, last_test_message = :message"
                    + " where id = :id",
            nativeQuery = true)
    int recordTest(
            @Param("id") UUID id, @Param("at") Instant at, @Param("ok") boolean ok, @Param("message") String message);
}
