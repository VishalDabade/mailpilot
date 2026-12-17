package com.mailpilot.content.template.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Category and sharing change with their own updates, which leave the template's version alone: the builder
 * saves on its own with that version while someone files the template elsewhere.
 */
public interface EmailTemplateRepository
        extends JpaRepository<EmailTemplate, UUID>, JpaSpecificationExecutor<EmailTemplate> {

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "update email_template set category_id = :category where id = :id", nativeQuery = true)
    int setCategory(@Param("id") UUID id, @Param("category") UUID category);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "update email_template set shared = :shared where id = :id", nativeQuery = true)
    int setShared(@Param("id") UUID id, @Param("shared") boolean shared);

    @Query(value = "select template_id from email_template_favorite where user_id = :userId", nativeQuery = true)
    List<UUID> favoritesOf(@Param("userId") UUID userId);

    @Modifying
    @Query(
            value = "insert into email_template_favorite (user_id, template_id, favorited_at)"
                    + " values (:userId, :id, :at) on conflict do nothing",
            nativeQuery = true)
    int favorite(@Param("userId") UUID userId, @Param("id") UUID id, @Param("at") Instant at);

    @Modifying
    @Query(
            value = "delete from email_template_favorite where user_id = :userId and template_id = :id",
            nativeQuery = true)
    int unfavorite(@Param("userId") UUID userId, @Param("id") UUID id);
}
