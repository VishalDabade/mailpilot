package com.mailpilot.audit.log.api;

import com.mailpilot.audit.log.application.AuditLog;
import com.mailpilot.audit.log.application.AuditLog.Entry;
import com.mailpilot.audit.log.application.AuditLog.Filter;
import com.mailpilot.audit.log.application.AuditLog.Scope;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Audit log search (module 36.2): a company's own log, and every log for platform staff. */
@RestController
public class AuditController {

    private final AuditLog auditLog;

    public AuditController(AuditLog auditLog) {
        this.auditLog = auditLog;
    }

    @GetMapping("/api/v1/audit/events")
    @RequiresPermission("audit.view")
    public ApiResponse<List<Entry>> own(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) UUID actorId,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) UUID entityId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        return ApiResponse.page(auditLog.searchOwn(
                new Filter(category, action, actorId, entityType, entityId, from, to), pageable(page, size)));
    }

    @GetMapping("/api/v1/audit/events/{id}")
    @RequiresPermission("audit.view")
    public ApiResponse<Entry> ownOne(@PathVariable UUID id) {
        return ApiResponse.of(auditLog.getOwn(id));
    }

    /**
     * Platform console. {@code tenantId} narrows to one company; {@code platformOnly} shows actions
     * that belong to no company (plans, staff, global settings).
     */
    @GetMapping("/api/v1/audit/admin/events")
    @RequiresPermission("platform.audit.view")
    public ApiResponse<List<Entry>> all(
            @RequestParam(required = false) UUID tenantId,
            @RequestParam(defaultValue = "false") boolean platformOnly,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) UUID actorId,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) UUID entityId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        return ApiResponse.page(auditLog.searchAll(
                new Scope(tenantId, platformOnly),
                new Filter(category, action, actorId, entityType, entityId, from, to),
                pageable(page, size)));
    }

    @GetMapping("/api/v1/audit/admin/events/{id}")
    @RequiresPermission("platform.audit.view")
    public ApiResponse<Entry> anyOne(@PathVariable UUID id) {
        return ApiResponse.of(auditLog.getAny(id));
    }

    private static Pageable pageable(int page, int size) {
        return PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 100));
    }
}
