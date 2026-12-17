package com.mailpilot.audience.activity.domain;

import com.mailpilot.audience.activity.domain.ActivityEntry.SubjectType;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ActivityRepository extends JpaRepository<ActivityEntry, UUID> {

    /** Newest first; {@code before} is the last id of the previous page (UUIDv7 ids sort by time). */
    @Query("select a from ActivityEntry a where a.subjectType = :type and a.subjectId = :id"
            + " and (:before is null or a.id < :before) order by a.id desc")
    List<ActivityEntry> page(
            @Param("type") SubjectType type, @Param("id") UUID subjectId, @Param("before") UUID before, Limit limit);

    @Modifying
    @Query("delete from ActivityEntry a where a.subjectType = :type and a.subjectId in :ids")
    int removeFor(@Param("type") SubjectType type, @Param("ids") List<UUID> subjectIds);
}
