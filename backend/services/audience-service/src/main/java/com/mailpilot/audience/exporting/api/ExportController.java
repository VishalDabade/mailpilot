package com.mailpilot.audience.exporting.api;

import com.mailpilot.audience.contact.application.ContactViews.CustomFilter;
import com.mailpilot.audience.exporting.application.ExportRunner;
import com.mailpilot.audience.exporting.application.ExportService;
import com.mailpilot.audience.exporting.application.ExportService.Download;
import com.mailpilot.audience.exporting.application.ExportViews.ColumnOption;
import com.mailpilot.audience.exporting.application.ExportViews.ExportInput;
import com.mailpilot.audience.exporting.application.ExportViews.ExportView;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.query.QuerySpec;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Contact exports (module.md 4.4): the contacts a filtered contact list shows (also a list's or a
 * group's), or chosen contacts, with chosen columns, as CSV or Excel. Up to 1,000 contacts are written
 * at once; larger exports run in the background and notify when ready. Files are kept 7 days.
 */
@RestController
@RequestMapping("/api/v1/audience/exports")
@Validated
@Tag(name = "Exports", description = "Export contacts to CSV and Excel files")
public class ExportController {

    private static final String EXPORT = "audience.contact.export";

    private final ExportService exports;
    private final ExportRunner runner;

    public ExportController(ExportService exports, ExportRunner runner) {
        this.exports = exports;
        this.runner = runner;
    }

    @GetMapping("/columns")
    @RequiresPermission(EXPORT)
    @Operation(summary = "The columns an export can have, custom fields included")
    public ApiResponse<List<ColumnOption>> columns() {
        return ApiResponse.of(exports.columns());
    }

    public record ExportRequest(
            @Size(max = 4) String format,
            @Size(max = 100) List<String> columns,
            @Size(max = 1000) List<UUID> contactIds) {

        ExportInput input() {
            return new ExportInput(format, columns, contactIds);
        }
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(EXPORT)
    @Operation(
            summary = "Export contacts",
            description = "Which contacts: the contact list's query parameters (filter, q, cf), or contactIds in"
                    + " the body. Up to 1,000 contacts the file is ready in the answer (status DONE); larger"
                    + " exports are QUEUED and the owner is notified.")
    public ApiResponse<ExportView> create(
            @QuerySpec(
                            filterable = {
                                "status",
                                "source",
                                "country",
                                "tagId",
                                "listId",
                                "groupId",
                                "ownerId",
                                "createdAt",
                                "updatedAt"
                            },
                            searchable = true)
                    PageQuery query,
            @RequestParam(name = "cf", required = false) List<String> custom,
            @Valid @RequestBody ExportRequest r) {
        ExportView created = exports.create(r.input(), query, CustomFilter.parse(custom));
        if (created.totalRows() != null && created.totalRows() <= ExportService.AT_ONCE) {
            runner.runNow(created.id());
            return ApiResponse.of(exports.get(created.id()));
        }
        return ApiResponse.of(created);
    }

    @GetMapping
    @RequiresPermission(EXPORT)
    @Operation(summary = "Past and running exports, newest first")
    public ApiResponse<List<ExportView>> history(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.page(exports.history(page, size));
    }

    @GetMapping("/{id}")
    @RequiresPermission(EXPORT)
    @Operation(summary = "One export, with its progress")
    public ApiResponse<ExportView> get(@PathVariable UUID id) {
        return ApiResponse.of(exports.get(id));
    }

    @GetMapping("/{id}/file")
    @RequiresPermission(EXPORT)
    @Operation(summary = "Download the file of a finished export (kept 7 days); written to the audit log")
    public ResponseEntity<InputStreamResource> file(@PathVariable UUID id) {
        Download d = exports.download(id);
        ResponseEntity.BodyBuilder ok = ResponseEntity.ok()
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(d.fileName(), StandardCharsets.UTF_8)
                                .build()
                                .toString())
                .contentType(MediaType.parseMediaType(d.contentType()));
        if (d.size() >= 0) {
            ok = ok.contentLength(d.size());
        }
        return ok.body(new InputStreamResource(d.content()));
    }
}
