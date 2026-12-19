package com.mailpilot.delivery.bounce.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.delivery.bounce.application.BounceMailboxService;
import com.mailpilot.delivery.bounce.application.BounceViews.MailboxInput;
import com.mailpilot.delivery.bounce.application.BounceViews.MailboxView;
import com.mailpilot.delivery.bounce.application.BounceViews.ReadResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Bounce mailboxes (T-01): read over IMAP for bounce reports and spam complaints. */
@RestController
@RequestMapping("/api/v1/delivery/bounce-mailboxes")
@Validated
@Tag(name = "Bounce mailboxes", description = "Mailboxes that receive bounce reports and spam complaints")
public class BounceMailboxController {

    private final BounceMailboxService mailboxes;

    public BounceMailboxController(BounceMailboxService mailboxes) {
        this.mailboxes = mailboxes;
    }

    public record MailboxRequest(
            @Size(max = 200) String name,
            @Size(max = 300) String host,
            Integer port,
            @Size(max = 20) String security,
            @Size(max = 400) String username,
            @Size(max = 600) String password,
            @Size(max = 300) String folder,
            Boolean enabled,
            @Size(max = 20) String authMethod,
            @Size(max = 200) String tenantId,
            @Size(max = 200) String clientId,
            @PositiveOrZero Long version) {

        MailboxInput input() {
            return new MailboxInput(
                    name, host, port, security, username, password, folder, enabled, authMethod, tenantId, clientId);
        }
    }

    @GetMapping
    @RequiresPermission("deliverability.provider.view")
    @Operation(summary = "The bounce mailboxes by name, with their last read")
    public ApiResponse<List<MailboxView>> list() {
        return ApiResponse.of(mailboxes.list());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("deliverability.provider.create")
    @Operation(summary = "Add a bounce mailbox")
    public ApiResponse<MailboxView> create(@Valid @RequestBody MailboxRequest r) {
        return ApiResponse.of(mailboxes.create(r.input()));
    }

    @PutMapping("/{id}")
    @RequiresPermission("deliverability.provider.update")
    @Operation(summary = "Change a bounce mailbox; an empty password (or client secret) keeps the saved one")
    public ApiResponse<MailboxView> update(@PathVariable UUID id, @Valid @RequestBody MailboxRequest r) {
        if (r.version() == null) {
            throw new BadRequestException(ErrorCodes.VALIDATION_FAILED, "version is required");
        }
        return ApiResponse.of(mailboxes.update(id, r.version(), r.input()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("deliverability.provider.delete")
    @Operation(summary = "Remove a bounce mailbox; what was found in it is kept")
    public void delete(@PathVariable UUID id) {
        mailboxes.delete(id);
    }

    @PostMapping("/{id}/read")
    @RequiresPermission("deliverability.provider.update")
    @Operation(summary = "Read the mailbox now (read-only)")
    public ApiResponse<ReadResult> read(@PathVariable UUID id) {
        return ApiResponse.of(mailboxes.readNow(id));
    }
}
