package com.mailpilot.content.template.domain;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TemplateCategoryRepository extends JpaRepository<TemplateCategory, UUID> {

    List<TemplateCategory> findAllByOrderByNameAsc();

    @Query("select count(c) > 0 from TemplateCategory c where lower(c.name) = lower(:name) and c.id <> :except")
    boolean nameTaken(@Param("name") String name, @Param("except") UUID except);

    /** How many templates the person can see in each category. */
    @Query(
            value = "select category_id as categoryId, count(*) as templates from email_template"
                    + " where category_id is not null and campaign_id is null and (shared or created_by = :me or :all)"
                    + " group by category_id",
            nativeQuery = true)
    List<Count> countTemplates(@Param("me") UUID me, @Param("all") boolean all);

    interface Count {
        UUID getCategoryId();

        long getTemplates();
    }
}
