package com.mailpilot.audience.segment.domain;

import com.mailpilot.common.audit.AuditedEntity;
import com.mailpilot.common.audit.NotAudited;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Saved rules that pick contacts (module.md 7). Shared by everyone who may see segments. Deleting one
 * removes it for good: it holds only rules (and, when static, which contacts matched).
 */
@Entity
@Table(name = "segment")
public class Segment extends AuditedEntity {

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 500)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private SegmentKind kind;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> definition = new LinkedHashMap<>();

    @NotAudited
    @Column(name = "snapshot_at")
    private Instant snapshotAt;

    @NotAudited
    @Column(name = "owner_name", nullable = false, length = 200)
    private String ownerName;

    protected Segment() {}

    public static Segment create(
            String name, String description, SegmentKind kind, Map<String, Object> definition, String ownerName) {
        Segment s = new Segment();
        s.name = name;
        s.description = description;
        s.kind = kind;
        s.definition = new LinkedHashMap<>(definition);
        s.ownerName = ownerName;
        return s;
    }

    /** @return the names of the attributes that changed */
    public List<String> update(String newName, String newDescription, SegmentKind newKind, Map<String, Object> rules) {
        List<String> changed = new ArrayList<>();
        if (!Objects.equals(name, newName)) {
            changed.add("name");
        }
        if (!Objects.equals(description, newDescription)) {
            changed.add("description");
        }
        if (kind != newKind) {
            changed.add("kind");
        }
        if (!Objects.equals(definition, rules)) {
            changed.add("definition");
        }
        name = newName;
        description = newDescription;
        kind = newKind;
        definition = new LinkedHashMap<>(rules);
        if (kind == SegmentKind.DYNAMIC) {
            snapshotAt = null;
        }
        return changed;
    }

    /** Notes that the static segment's contacts were just worked out again. */
    public void snapshotTaken(Instant at) {
        snapshotAt = at;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public SegmentKind getKind() {
        return kind;
    }

    public Map<String, Object> getDefinition() {
        return definition;
    }

    public Instant getSnapshotAt() {
        return snapshotAt;
    }

    public String getOwnerName() {
        return ownerName;
    }
}
