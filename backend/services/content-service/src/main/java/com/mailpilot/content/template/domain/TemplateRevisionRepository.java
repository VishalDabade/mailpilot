package com.mailpilot.content.template.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TemplateRevisionRepository extends JpaRepository<TemplateRevision, UUID> {

    /** What a list of versions shows, without the content. */
    interface Summary {
        UUID getId();

        int getNumber();

        int getHtmlBytes();

        Instant getSavedAt();

        String getSavedByName();
    }

    /** Newest first. */
    List<Summary> findByTemplateIdOrderByNumberDesc(UUID templateId);

    Optional<Summary> findFirstByTemplateIdOrderByNumberDesc(UUID templateId);

    Optional<TemplateRevision> findByIdAndTemplateId(UUID id, UUID templateId);

    /** Removes all but the newest {@code keep}. */
    @Modifying
    @Query(
            value = "delete from email_template_revision where template_id = :templateId and number <="
                    + " (select coalesce(max(number), 0) from email_template_revision where template_id = :templateId)"
                    + " - :keep",
            nativeQuery = true)
    int trim(@Param("templateId") UUID templateId, @Param("keep") int keep);
}
