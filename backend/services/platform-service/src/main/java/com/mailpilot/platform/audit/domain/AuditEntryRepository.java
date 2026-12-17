package com.mailpilot.platform.audit.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuditEntryRepository extends JpaRepository<AuditEntry, UUID>, JpaSpecificationExecutor<AuditEntry> {

    /** Adds an entry; the same id a second time (a repeated delivery) changes nothing. @return rows added */
    @Modifying
    @Query(
            value =
                    """
                    insert into audit_entry (id, occurred_at, received_at, source, action, entity_type, entity_id,
                                             actor_id, actor_name, trace_id, changes)
                    values (:#{#e.id()}, :#{#e.occurredAt()}, :#{#e.receivedAt()}, :#{#e.source()}, :#{#e.action()},
                            :#{#e.entityType()}, :#{#e.entityId()}, :#{#e.actorId()}, :#{#e.actorName()},
                            :#{#e.traceId()}, cast(:#{#e.changesJson()} as jsonb))
                    on conflict (id) do nothing
                    """,
            nativeQuery = true)
    int insertOnce(@Param("e") NewEntry e);

    /** A new entry; {@code changesJson} is the [{field, before, after}] array as JSON text. */
    record NewEntry(
            UUID id,
            Instant occurredAt,
            Instant receivedAt,
            String source,
            String action,
            String entityType,
            String entityId,
            UUID actorId,
            String actorName,
            String traceId,
            String changesJson) {}

    /** The kinds of record the log holds, for the screen's filter. */
    @Query(value = "select distinct entity_type from audit_entry order by entity_type", nativeQuery = true)
    List<String> entityTypes();

    /** Who appears in the log, each with the name of their latest entry, for the screen's filter. */
    @Query(
            value =
                    """
                    select distinct on (actor_id) cast(actor_id as varchar) as id, actor_name as name
                    from audit_entry where actor_id is not null
                    order by actor_id, occurred_at desc
                    limit 500
                    """,
            nativeQuery = true)
    List<ActorRow> actors();

    interface ActorRow {
        String getId();

        String getName();
    }

    @Modifying
    @Query(value = "delete from audit_entry where occurred_at < :cutoff", nativeQuery = true)
    int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
