package com.mailpilot.common.audit.testapp;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ContactRepository extends JpaRepository<Contact, UUID> {

    /** Restore screens need deleted rows, which @SQLRestriction hides from JPQL. */
    @Query(value = "select count(*) from contact where deleted_at is not null", nativeQuery = true)
    long countDeleted();
}
