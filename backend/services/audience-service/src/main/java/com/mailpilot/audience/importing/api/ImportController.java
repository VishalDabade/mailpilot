package com.mailpilot.audience.importing.api;

import com.mailpilot.audience.importing.application.ImportSample;
import com.mailpilot.audience.importing.application.ImportSample.SampleFile;
import com.mailpilot.audience.importing.application.ImportService;
import com.mailpilot.audience.importing.application.ImportViews.ImportView;
import com.mailpilot.audience.importing.application.ImportViews.RejectedRow;
import com.mailpilot.audience.importing.application.ImportViews.StartInput;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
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

/**
 * Contact imports (module.md 4.3): upload a .csv or .xlsx file, match its columns to contact fields,
 * choose what happens to known addresses and where new contacts go, then follow the run in the
 * background. Rejected rows can be downloaded as a report.
 */
@RestController
@RequestMapping("/api/v1/audience/imports")
@Validated
@Tag(name = "Imports", description = "Import contacts from CSV and Excel files")
public class ImportController {

    private static final String IMPORT = "audience.contact.import";

    private final ImportService imports;
    private final ImportSample sample;

    public ImportController(ImportService imports, ImportSample sample) {
        this.imports = imports;
        this.sample = sample;
    }

    @GetMapping("/sample")
    @RequiresPermission(IMPORT)
    @Operation(
            summary = "A sample file to fill in",
            description = "format CSV or XLSX. The header names every column the import matches by itself"
                    + " (custom fields included); three example rows show the accepted formats.")
    public ResponseEntity<byte[]> sample(@RequestParam(defaultValue = "CSV") String format) {
        SampleFile file = sample.build(format);
        return ResponseEntity.ok()
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(file.fileName(), StandardCharsets.UTF_8)
                                .build()
                                .toString())
                .contentType(MediaType.parseMediaType(file.contentType()))
                .body(file.content());
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(IMPORT)
    @Operation(
            summary = "Upload a file to import",
            description = "A .csv (UTF-8) or .xlsx file up to 50 MB. Returns its columns, first rows and a"
                    + " suggested match of columns to fields; nothing is imported until it is started.")
    public ApiResponse<ImportView> upload(@RequestPart("file") MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return ApiResponse.of(imports.upload(file.getOriginalFilename(), file.getSize(), in));
        } catch (IOException e) {
            String why = "The file could not be received";
            throw new BusinessRuleException(
                    "FILE_UNREADABLE", why, List.of(new ApiFieldError("file", "FILE_UNREADABLE", why)));
        }
    }

    @GetMapping
    @RequiresPermission(IMPORT)
    @Operation(summary = "Past and running imports, newest first")
    public ApiResponse<List<ImportView>> history(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.page(imports.history(page, size));
    }

    @GetMapping("/{id}")
    @RequiresPermission(IMPORT)
    @Operation(summary = "One import, with its progress")
    public ApiResponse<ImportView> get(@PathVariable UUID id) {
        return ApiResponse.of(imports.get(id));
    }

    public record StartRequest(
            Map<String, String> mapping,
            @Size(max = 6) String duplicates,
            @Size(max = 16) String status,
            boolean consent,
            UUID listId,
            UUID groupId,
            @Size(max = 20) List<UUID> tagIds) {

        StartInput input() {
            return new StartInput(mapping, duplicates, status, consent, listId, groupId, tagIds);
        }
    }

    @PostMapping("/{id}/start")
    @RequiresPermission(IMPORT)
    @Operation(
            summary = "Start an uploaded import with these choices",
            description = "mapping: column number to email, firstName, lastName, phone, company, country, city,"
                    + " dateOfBirth, tags or custom:<key>. duplicates: SKIP or UPDATE. status: SUBSCRIBED (needs"
                    + " consent) or UNSUBSCRIBED.")
    public ApiResponse<ImportView> start(@PathVariable UUID id, @Valid @RequestBody StartRequest r) {
        return ApiResponse.of(imports.start(id, r.input()));
    }

    @PostMapping("/{id}/cancel")
    @RequiresPermission(IMPORT)
    @Operation(summary = "Stop a waiting or running import; contacts already imported stay")
    public ApiResponse<ImportView> cancel(@PathVariable UUID id) {
        return ApiResponse.of(imports.cancel(id));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission(IMPORT)
    @Operation(summary = "Throw away an upload that was not started")
    public void discard(@PathVariable UUID id) {
        imports.discard(id);
    }

    @GetMapping("/{id}/rejected")
    @RequiresPermission(IMPORT)
    @Operation(summary = "The rejected rows with their values by field, to correct and import again")
    public ApiResponse<List<RejectedRow>> rejected(@PathVariable UUID id) {
        return ApiResponse.of(imports.rejectedRows(id));
    }

    @GetMapping("/{id}/errors")
    @RequiresPermission(IMPORT)
    @Operation(summary = "The rejected rows as a CSV file: row, email, problem")
    public ResponseEntity<byte[]> errors(@PathVariable UUID id) {
        byte[] body = imports.errorReport(id).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(imports.errorReportName(id), StandardCharsets.UTF_8)
                                .build()
                                .toString())
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(body);
    }
}
