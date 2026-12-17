package com.mailpilot.audience.suppression.api;

import com.mailpilot.audience.suppression.application.SuppressionImportRunner;
import com.mailpilot.audience.suppression.application.SuppressionImports;
import com.mailpilot.audience.suppression.application.SuppressionService;
import com.mailpilot.audience.suppression.application.SuppressionViews.AddResult;
import com.mailpilot.audience.suppression.application.SuppressionViews.LiftResult;
import com.mailpilot.audience.suppression.application.SuppressionViews.SuppressionEventView;
import com.mailpilot.audience.suppression.application.SuppressionViews.SuppressionImportView;
import com.mailpilot.audience.suppression.application.SuppressionViews.SuppressionRow;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.PermissionDeniedException;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.query.QuerySpec;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** The suppression list (module.md 18): addresses that never get marketing email. */
@RestController
@RequestMapping("/api/v1/audience/suppressions")
@Validated
@Tag(name = "Suppression", description = "Addresses that never get marketing email")
public class SuppressionController {

    static final String VIEW = "deliverability.suppression.view";
    static final String CREATE = "deliverability.suppression.create";
    static final String DELETE = "deliverability.suppression.delete";
    static final String IMPORT = "deliverability.suppression.import";
    static final String EXPORT = "deliverability.suppression.export";

    private final SuppressionService suppressions;
    private final SuppressionImports imports;
    private final SuppressionImportRunner runner;

    public SuppressionController(
            SuppressionService suppressions, SuppressionImports imports, SuppressionImportRunner runner) {
        this.suppressions = suppressions;
        this.imports = imports;
        this.runner = runner;
    }

    @GetMapping
    @RequiresPermission(VIEW)
    @Operation(summary = "The suppressed addresses, page by page; q searches the address")
    public ApiResponse<List<SuppressionRow>> list(
            @QuerySpec(
                            sortable = {"email", "createdAt", "reason"},
                            filterable = {"reason", "source"},
                            defaultSort = "createdAt,desc",
                            searchable = true)
                    PageQuery query) {
        return ApiResponse.page(suppressions.list(query));
    }

    public record AddRequest(
            @NotNull @Size(min = 1, max = 5000) List<@Size(max = 1000) String> emails,
            @Size(max = 20) String reason,
            @Size(max = 500) String note) {}

    @PostMapping
    @RequiresPermission(CREATE)
    @Operation(
            summary = "Suppress up to 1,000 addresses",
            description = "Their contacts become bounced, complained or suppressed, after the reason. Addresses"
                    + " already on the list keep their reason; text that is not an address is returned.")
    public ApiResponse<AddResult> add(@Valid @RequestBody AddRequest r) {
        return ApiResponse.of(suppressions.add(r.emails(), r.reason(), r.note()));
    }

    public record LiftRequest(
            @NotNull @Size(min = 1, max = 1000) List<@Size(max = 254) String> emails, @Size(max = 500) String reason) {}

    @PostMapping("/lift")
    @RequiresPermission(DELETE)
    @Operation(
            summary = "Take addresses off the list, with a reason",
            description = "Their contacts become unsubscribed; subscribing them again needs the person's consent.")
    public ApiResponse<LiftResult> lift(@Valid @RequestBody LiftRequest r) {
        return ApiResponse.of(suppressions.lift(r.emails(), r.reason()));
    }

    @GetMapping("/history")
    @RequiresPermission(VIEW)
    @Operation(summary = "Every time an address was put on the list or taken off it, newest first")
    public ApiResponse<List<SuppressionEventView>> history(@RequestParam @Size(max = 254) String email) {
        return ApiResponse.of(suppressions.history(email));
    }

    @GetMapping(value = "/export", produces = "text/csv")
    @RequiresPermission(EXPORT)
    @Operation(summary = "The list (or what the filters find) as a CSV file")
    public void export(
            @QuerySpec(
                            sortable = {"email", "createdAt", "reason"},
                            filterable = {"reason", "source"},
                            defaultSort = "createdAt,desc",
                            searchable = true)
                    PageQuery query,
            HttpServletResponse response)
            throws IOException {
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader(
                "Content-Disposition",
                "attachment; filename=\"suppression-list-" + LocalDate.now(ZoneOffset.UTC) + ".csv\"");
        Writer out = new OutputStreamWriter(response.getOutputStream(), StandardCharsets.UTF_8);
        suppressions.export(query, out);
    }

    public record SuppressContactRequest(@Size(max = 20) String reason, @Size(max = 500) String note) {}

    @PostMapping("/contacts/{contactId}")
    @RequiresPermission(CREATE)
    @Operation(summary = "Suppress one contact's address (the contact page)")
    public ApiResponse<AddResult> suppressContact(
            @PathVariable UUID contactId, @Valid @RequestBody SuppressContactRequest r) {
        if (!MailPilotSecurity.currentUser()
                .map(u -> u.hasPermission("audience.contact.view"))
                .orElse(false)) {
            throw new PermissionDeniedException("Suppressing a contact needs permission to see contacts");
        }
        return ApiResponse.of(suppressions.suppressContact(contactId, r.reason(), r.note()));
    }

    @PostMapping(value = "/imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(IMPORT)
    @Operation(
            summary = "Import a file of addresses to suppress",
            description = "A .csv (UTF-8) or .xlsx file up to 20 MB, with a column titled Email (or the addresses"
                    + " in the first column) and optionally Reason. Small files are read at once; larger ones in"
                    + " the background, with a notification.")
    public ApiResponse<SuppressionImportView> upload(
            @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) @Size(max = 20) String reason,
            @RequestParam(required = false) @Size(max = 500) String note) {
        SuppressionImportView created;
        try (InputStream in = file.getInputStream()) {
            created = imports.upload(file.getOriginalFilename(), file.getSize(), in, reason, note);
        } catch (IOException e) {
            String why = "The file could not be received";
            throw new BusinessRuleException(
                    "FILE_UNREADABLE", why, List.of(new ApiFieldError("file", "FILE_UNREADABLE", why)));
        }
        if (created.fileSize() <= SuppressionImportRunner.AT_ONCE_BYTES) {
            runner.runNow(created.id());
            return ApiResponse.of(imports.get(created.id()));
        }
        return ApiResponse.of(created);
    }

    @GetMapping("/imports")
    @RequiresPermission(IMPORT)
    @Operation(summary = "Suppression imports, newest first")
    public ApiResponse<List<SuppressionImportView>> imports(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return ApiResponse.page(imports.history(page, size));
    }

    @GetMapping("/imports/{id}")
    @RequiresPermission(IMPORT)
    @Operation(summary = "One suppression import, with its counts")
    public ApiResponse<SuppressionImportView> importById(@PathVariable UUID id) {
        return ApiResponse.of(imports.get(id));
    }
}
