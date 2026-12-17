package com.mailpilot.audience.field.api;

import com.mailpilot.audience.field.application.ContactFormService;
import com.mailpilot.audience.field.application.ContactFormService.FormField;
import com.mailpilot.audience.field.application.ContactFormService.FormSetting;
import com.mailpilot.audience.field.application.FieldService;
import com.mailpilot.audience.field.application.FieldViews.FieldInput;
import com.mailpilot.audience.field.application.FieldViews.FieldView;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Custom fields of contacts (module.md 4, contact attributes). */
@RestController
@RequestMapping("/api/v1/audience/fields")
@Tag(name = "Custom fields", description = "Contact attributes you add yourself")
public class FieldController {

    private final FieldService fields;
    private final ContactFormService form;

    public FieldController(FieldService fields, ContactFormService form) {
        this.fields = fields;
        this.form = form;
    }

    @GetMapping("/form")
    @RequiresPermission({
        "audience.field.view",
        "audience.contact.view",
        "audience.contact.create",
        "audience.contact.update",
        "audience.contact.import"
    })
    @Operation(summary = "The Add / Edit contact form: every field in order, shown or not, required or not")
    public ApiResponse<List<FormField>> form() {
        return ApiResponse.of(form.form());
    }

    public record FormSettingRequest(
            @NotBlank @Size(max = 10) String kind,
            @NotBlank @Size(max = 40) String key,
            boolean shown,
            boolean required) {}

    public record FormRequest(@NotNull @Size(max = 300) List<@NotNull @Valid FormSettingRequest> fields) {}

    @PutMapping("/form")
    @RequiresPermission("audience.field.update")
    @Operation(summary = "Set the contact form: the order given, and for each field shown and required")
    public ApiResponse<List<FormField>> saveForm(@Valid @RequestBody FormRequest r) {
        return ApiResponse.of(form.save(r.fields().stream()
                .map(f -> new FormSetting(f.kind(), f.key(), f.shown(), f.required()))
                .toList()));
    }

    @PostMapping("/form/reset")
    @RequiresPermission("audience.field.update")
    @Operation(summary = "Put the contact form back to its defaults")
    public ApiResponse<List<FormField>> resetForm() {
        return ApiResponse.of(form.reset());
    }

    @GetMapping
    @RequiresPermission({"audience.field.view", "audience.contact.view"})
    @Operation(summary = "Every custom field, in order")
    public ApiResponse<List<FieldView>> list() {
        return ApiResponse.of(fields.list());
    }

    public record FieldRequest(
            @NotBlank @Size(max = 100) String label,
            @Size(max = 10) String type,
            @Size(max = 100) List<String> choices,
            boolean required) {

        FieldInput input() {
            return new FieldInput(label, type, choices, required);
        }
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("audience.field.create")
    @Operation(summary = "Add a field: text, number, date, yes/no or choice")
    public ApiResponse<FieldView> create(@Valid @RequestBody FieldRequest r) {
        return ApiResponse.of(fields.create(r.input()));
    }

    public record UpdateRequest(@NotNull @PositiveOrZero Long version, @NotNull @Valid FieldRequest field) {}

    @PutMapping("/{id}")
    @RequiresPermission("audience.field.update")
    @Operation(summary = "Change a field's label, choices or whether it is required; its type stays")
    public ApiResponse<FieldView> update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        return ApiResponse.of(fields.update(id, r.version(), r.field().input()));
    }

    public record OrderRequest(@NotNull @Size(max = 200) List<UUID> ids) {}

    @PutMapping("/order")
    @RequiresPermission("audience.field.update")
    @Operation(summary = "Put the fields in this order")
    public ApiResponse<List<FieldView>> order(@Valid @RequestBody OrderRequest r) {
        return ApiResponse.of(fields.reorder(r.ids()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("audience.field.delete")
    @Operation(summary = "Delete a field and its value on every contact")
    public void delete(@PathVariable UUID id) {
        fields.delete(id);
    }
}
