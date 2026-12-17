package com.mailpilot.platform.audit.api;

import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.query.QuerySpec;
import com.mailpilot.platform.audit.application.AuditLogService;
import com.mailpilot.platform.audit.application.AuditViews.EntryView;
import com.mailpilot.platform.audit.application.AuditViews.FilterOptions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The audit log (F-05): who changed what, and when, across MailPilot. Read-only. */
@RestController
@RequestMapping("/api/v1/platform/audit-log")
@Tag(name = "Audit log", description = "Who changed what, and when, in every service")
public class AuditLogController {

    private static final DateTimeFormatter FILE_TIME =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmm").withZone(ZoneOffset.UTC);

    private final AuditLogService log;
    private final Clock clock;

    public AuditLogController(AuditLogService log, Clock clock) {
        this.log = log;
        this.clock = clock;
    }

    @GetMapping
    @RequiresPermission("audit.log.view")
    @Operation(
            summary = "Audit entries, latest first. Filters: occurredAt (gte/lte/between), actorId, action,"
                    + " entityType, entityId, source; q searches the person's name or the record id")
    public ApiResponse<List<EntryView>> search(
            @QuerySpec(
                            sortable = {"occurredAt"},
                            filterable = {"occurredAt", "actorId", "action", "entityType", "entityId", "source"},
                            defaultSort = "occurredAt,desc",
                            searchable = true)
                    PageQuery query) {
        return ApiResponse.page(log.search(query));
    }

    @GetMapping("/filters")
    @RequiresPermission("audit.log.view")
    @Operation(summary = "The actions, record types and people the filters offer")
    public ApiResponse<FilterOptions> filters() {
        return ApiResponse.of(log.filterOptions());
    }

    @GetMapping("/{id}")
    @RequiresPermission("audit.log.view")
    @Operation(summary = "One audit entry with every changed field")
    public ApiResponse<EntryView> get(@PathVariable UUID id) {
        return ApiResponse.of(log.get(id));
    }

    /** The same filters as the list; the export is itself recorded in the audit log. */
    @GetMapping("/export")
    @RequiresPermission("audit.log.export")
    @Operation(summary = "The entries the filters find, as a CSV file (at most 50,000)")
    public ResponseEntity<byte[]> export(
            @QuerySpec(
                            sortable = {"occurredAt"},
                            filterable = {"occurredAt", "actorId", "action", "entityType", "entityId", "source"},
                            defaultSort = "occurredAt,desc",
                            searchable = true)
                    PageQuery query) {
        MailPilotPrincipal me = MailPilotSecurity.currentUser().orElseThrow();
        StringWriter csv = new StringWriter();
        log.export(query, me.userId(), me.name(), csv);
        String file = "audit-log-" + FILE_TIME.format(clock.instant()) + ".csv";
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }
}
