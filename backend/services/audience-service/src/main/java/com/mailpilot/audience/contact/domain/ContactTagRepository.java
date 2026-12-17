package com.mailpilot.audience.contact.domain;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ContactTagRepository extends JpaRepository<ContactTag, ContactTag.Key> {

    @Query("select ct from ContactTag ct where ct.key.contactId in :ids")
    List<ContactTag> findAllForContacts(@Param("ids") Collection<UUID> contactIds);

    @Modifying
    @Query("delete from ContactTag ct where ct.key.contactId = :contact and ct.key.tagId in :tags")
    int remove(@Param("contact") UUID contactId, @Param("tags") Collection<UUID> tagIds);

    interface TagCount {
        UUID getTagId();

        long getContacts();
    }

    /** Live contacts per tag. */
    @Query(
            value = "select ct.tag_id as tagId, count(*) as contacts from contact_tag ct"
                    + " join contact c on c.id = ct.contact_id and c.deleted_at is null group by ct.tag_id",
            nativeQuery = true)
    List<TagCount> countPerTag();
}
