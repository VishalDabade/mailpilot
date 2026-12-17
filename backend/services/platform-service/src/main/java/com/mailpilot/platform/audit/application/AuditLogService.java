package com.mailpilot.platform.audit.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.common.web.query.FilterCriterion;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.trace.TraceIds;
import com.mailpilot.platform.audit.application.AuditViews.Actor;
import com.mailpilot.platform.audit.application.AuditViews.Change;
import com.mailpilot.platform.audit.application.AuditViews.EntryView;
import com.mailpilot.platform.audit.application.AuditViews.FilterOptions;
import com.mailpilot.platform.audit.application.AuditViews.Incoming;
import com.mailpilot.platform.audit.domain.AuditEntry;
import com.mailpilot.platform.audit.domain.AuditEntryRepository;
import com.mailpilot.platform.audit.domain.AuditEntryRepository.NewEntry;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The audit log (F-05): stores what the services report, and finds and exports it. */
@Service
public class AuditLogService {

    public static final String SOURCE = "platform-service";

    /** A value under such a name never reaches the log, whatever the sending service did. */
    private static final Pattern SECRET_FIELD =
            Pattern.compile("(?i).*(password|secret|token|hash|otp|api.?key|credential).*");

    private static final String HIDDEN = "***";
    private static final int MAX_VALUE_LENGTH = 2000;
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "occurredAt", "id");

    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);

    private final AuditEntryRepository entries;
    private final AuditProperties props;
    private final ObjectMapper json;
    private final Clock clock;

    public AuditLogService(AuditEntryRepository entries, AuditProperties props, ObjectMapper json, Clock clock) {
        this.entries = entries;
        this.props = props;
        this.json = json;
        this.clock = clock;
    }

    /** Stores one reported change; the same id again is ignored. @return false for a repeat */
    @Transactional
    public boolean record(Incoming in) {
        Objects.requireNonNull(in.id(), "id");
        String action = in.action() == null ? "" : in.action().trim().toUpperCase(java.util.Locale.ROOT);
        if (!AuditSpecifications.ACTIONS.contains(action)) {
            throw new IllegalArgumentException("Unknown audit action " + in.action());
        }
        List<Map<String, Object>> changes = new ArrayList<>();
        for (Change c : in.changes() == null ? List.<Change>of() : in.changes()) {
            Map<String, Object> row = new LinkedHashMap<>();
            boolean secret =
                    c.field() != null && SECRET_FIELD.matcher(c.field()).matches();
            row.put("field", cut(c.field(), 200));
            row.put("before", secret ? hide(c.before()) : value(c.before()));
            row.put("after", secret ? hide(c.after()) : value(c.after()));
            changes.add(row);
        }
        int added = entries.insertOnce(new NewEntry(
                in.id(),
                Objects.requireNonNullElseGet(in.occurredAt(), clock::instant),
                clock.instant(),
                cut(Objects.requireNonNullElse(in.source(), "unknown"), 60),
                action,
                cut(Objects.requireNonNullElse(in.entityType(), "Unknown"), 100),
                cut(Objects.requireNonNullElse(in.entityId(), "-"), 100),
                in.actorId(),
                cut(in.actorName(), 200),
                cut(in.traceId(), 100),
                toJson(changes)));
        return added == 1;
    }

    @Transactional(readOnly = true)
    public Page<EntryView> search(PageQuery query) {
        return entries.findAll(AuditSpecifications.of(query), PageRequest.of(query.page(), query.size(), NEWEST_FIRST))
                .map(AuditLogService::view);
    }

    @Transactional(readOnly = true)
    public EntryView get(UUID id) {
        return entries.findById(id)
                .map(AuditLogService::view)
                .orElseThrow(() -> new NotFoundException(ErrorCodes.NOT_FOUND, "Audit entry not found"));
    }

    @Transactional(readOnly = true)
    public FilterOptions filterOptions() {
        List<Actor> actors = entries.actors().stream()
                .map(a -> new Actor(UUID.fromString(a.getId()), displayName(UUID.fromString(a.getId()), a.getName())))
                .sorted((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.name(), b.name()))
                .toList();
        return new FilterOptions(AuditSpecifications.ACTIONS.stream().sorted().toList(), entries.entityTypes(), actors);
    }

    /**
     * Writes the entries the filters find as CSV, newest first, and records the export itself.
     *
     * @throws BusinessRuleException EXPORT_TOO_LARGE when more than the export limit match
     */
    @Transactional
    public int export(PageQuery query, UUID actorId, String actorName, Writer out) {
        Specification<AuditEntry> filter = AuditSpecifications.of(query);
        long total = entries.count(filter);
        if (total > props.exportLimit()) {
            throw new BusinessRuleException(
                    "EXPORT_TOO_LARGE",
                    "The filters match " + total + " entries; one export holds at most " + props.exportLimit()
                            + ". Narrow the date range or other filters.");
        }
        try {
            out.write('﻿'); // lets spreadsheet programs read the file as UTF-8
            Csv.row(
                    out,
                    "Time (UTC)",
                    "Person",
                    "Person id",
                    "Action",
                    "Record type",
                    "Record id",
                    "Changes",
                    "Service",
                    "Trace id");
            int page = 0;
            int written = 0;
            Page<AuditEntry> batch;
            do {
                batch = entries.findAll(filter, PageRequest.of(page++, 1000, NEWEST_FIRST));
                for (AuditEntry e : batch) {
                    EntryView v = view(e);
                    Csv.row(
                            out,
                            v.occurredAt().toString(),
                            v.actorName(),
                            v.actorId() == null ? "" : v.actorId().toString(),
                            v.action(),
                            v.entityType(),
                            v.entityId(),
                            v.changes().stream().map(AuditLogService::describe).collect(Collectors.joining("; ")),
                            v.source(),
                            v.traceId());
                    written++;
                }
            } while (batch.hasNext());
            out.flush();
            recordExport(query, actorId, actorName, written);
            return written;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Removes entries past the retention period. @return entries removed */
    @Transactional
    public int removeOld() {
        int removed = entries.deleteOlderThan(clock.instant().minus(props.retention()));
        if (removed > 0) {
            log.info("Removed {} audit entries older than {}", removed, props.retention());
        }
        return removed;
    }

    /** An export is itself in the log: who took which entries out, and how many. */
    private void recordExport(PageQuery query, UUID actorId, String actorName, int rows) {
        List<Change> details = new ArrayList<>();
        for (FilterCriterion f : query.filters()) {
            details.add(new Change(
                    "filter " + f.field(),
                    null,
                    f.operator().name().toLowerCase(java.util.Locale.ROOT) + " " + String.join(", ", f.values())));
        }
        query.search().ifPresent(q -> details.add(new Change("search", null, q)));
        details.add(new Change("rows", null, rows));
        record(new Incoming(
                UuidV7.generate(),
                clock.instant(),
                SOURCE,
                "EXPORT",
                "AuditLog",
                "csv",
                actorId,
                actorName,
                TraceIds.current(),
                details));
    }

    static EntryView view(AuditEntry e) {
        List<Change> changes = e.getChanges().stream()
                .map(c -> new Change(String.valueOf(c.get("field")), c.get("before"), c.get("after")))
                .toList();
        return new EntryView(
                e.getId(),
                e.getOccurredAt(),
                e.getActorId(),
                displayName(e.getActorId(), e.getActorName()),
                e.getAction(),
                e.getEntityType(),
                e.getEntityId(),
                e.getSource(),
                e.getTraceId(),
                changes);
    }

    private static String displayName(UUID actorId, String name) {
        if (AuditEntry.SYSTEM.equals(actorId)) {
            return "System";
        }
        return name == null || name.isBlank() ? "Unknown person" : name;
    }

    private static String describe(Change c) {
        return c.field() + ": " + text(c.before()) + " → " + text(c.after());
    }

    private static String text(Object value) {
        return value == null ? "(empty)" : String.valueOf(value);
    }

    private static Object hide(Object value) {
        return value == null ? null : HIDDEN;
    }

    /** Numbers and yes/no stay as they are; anything else becomes text of a sane length. */
    private static Object value(Object value) {
        if (value == null || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        return cut(String.valueOf(value), MAX_VALUE_LENGTH);
    }

    private static String cut(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Audit changes cannot be written as JSON", e);
        }
    }
}
