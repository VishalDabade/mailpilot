package com.mailpilot.identity.account.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.query.QuerySpec;
import com.mailpilot.identity.account.application.AccessLogService;
import com.mailpilot.identity.account.application.AccessViews.AccessEventView;
import com.mailpilot.identity.account.application.AccessViews.PermissionChangeView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The Security screens: refused requests and changes to access. */
@RestController
@RequestMapping("/api/v1/identity")
@Tag(name = "Security log", description = "Refused requests and the history of access changes")
public class SecurityLogController {

    private final AccessLogService log;

    public SecurityLogController(AccessLogService log) {
        this.log = log;
    }

    @GetMapping("/access-events")
    @RequiresPermission("audit.access.view")
    @Operation(summary = "Refused requests (401 and 403), latest first. Filters: userId, outcome")
    public ApiResponse<List<AccessEventView>> accessEvents(
            @QuerySpec(
                            sortable = {"occurredAt"},
                            filterable = {"userId", "outcome"},
                            defaultSort = "occurredAt,desc")
                    PageQuery query) {
        return ApiResponse.page(log.accessEvents(query));
    }

    @GetMapping("/permission-changes")
    @RequiresPermission("audit.access.view")
    @Operation(
            summary =
                    "Changes to roles, user access and permissions, latest first. Filters: targetType, targetId, actorId")
    public ApiResponse<List<PermissionChangeView>> permissionChanges(
            @QuerySpec(
                            sortable = {"occurredAt"},
                            filterable = {"targetType", "targetId", "actorId"},
                            defaultSort = "occurredAt,desc")
                    PageQuery query) {
        return ApiResponse.page(log.permissionChanges(query));
    }
}
