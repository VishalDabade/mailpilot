package com.mailpilot.audience.activity.domain;

import com.mailpilot.common.web.id.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

/**
 * One thing that happened to a contact, list or group. Never changed afterwards. New entries are known
 * to be new, so many are inserted in batches without first looking each one up.
 */
@Entity
@Table(name = "audience_activity")
public class ActivityEntry implements Persistable<UUID> {

    public enum SubjectType {
        CONTACT,
        LIST,
        GROUP,
        SEGMENT
    }

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "subject_type", nullable = false, length = 10)
    private SubjectType subjectType;

    @Column(name = "subject_id", nullable = false)
    private UUID subjectId;

    @Column(nullable = false, length = 40)
    private String type;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "actor_id")
    private UUID actorId;

    @Column(name = "actor_name", length = 200)
    private String actorName;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> details = new LinkedHashMap<>();

    @Transient
    private boolean fresh = true;

    protected ActivityEntry() {}

    public ActivityEntry(
            SubjectType subjectType,
            UUID subjectId,
            String type,
            Instant occurredAt,
            UUID actorId,
            String actorName,
            Map<String, Object> details) {
        this.id = UuidV7.generate();
        this.subjectType = subjectType;
        this.subjectId = subjectId;
        this.type = type;
        this.occurredAt = occurredAt;
        this.actorId = actorId;
        this.actorName = actorName;
        this.details = new LinkedHashMap<>(details);
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return fresh;
    }

    @PostPersist
    @PostLoad
    void stored() {
        fresh = false;
    }

    public SubjectType getSubjectType() {
        return subjectType;
    }

    public UUID getSubjectId() {
        return subjectId;
    }

    public String getType() {
        return type;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public UUID getActorId() {
        return actorId;
    }

    public String getActorName() {
        return actorName;
    }

    public Map<String, Object> getDetails() {
        return Map.copyOf(details);
    }
}
