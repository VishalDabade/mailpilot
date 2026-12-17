package com.mailpilot.delivery.sender.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.delivery.sender.application.DomainViews.SenderView;
import com.mailpilot.delivery.sender.application.SenderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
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

/** Senders (D-01): From addresses on verified sending domains. */
@RestController
@RequestMapping("/api/v1/delivery/senders")
@Validated
@Tag(name = "Senders", description = "From names and addresses on verified domains")
public class SenderController {

    private final SenderService senders;

    public SenderController(SenderService senders) {
        this.senders = senders;
    }

    /** People who send test emails or set up campaigns choose a sender too, so they may list them. */
    @GetMapping
    @RequiresPermission({
        "deliverability.sender.view",
        "design.template.test",
        "campaign.campaign.create",
        "campaign.campaign.update"
    })
    @Operation(summary = "All senders by address, with whether each can send")
    public ApiResponse<List<SenderView>> list() {
        return ApiResponse.of(senders.list());
    }

    public record CreateRequest(
            @Size(max = 400) String email, @Size(max = 200) String name, @Size(max = 400) String replyTo) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("deliverability.sender.create")
    @Operation(summary = "Add a sender on a verified domain; the first becomes the default")
    public ApiResponse<SenderView> create(@Valid @RequestBody CreateRequest r) {
        return ApiResponse.of(senders.create(r.email(), r.name(), r.replyTo()));
    }

    public record UpdateRequest(
            @NotNull @PositiveOrZero Long version, @Size(max = 200) String name, @Size(max = 400) String replyTo) {}

    @PutMapping("/{id}")
    @RequiresPermission("deliverability.sender.update")
    @Operation(summary = "Change a sender's name and reply-to (the address never changes)")
    public ApiResponse<SenderView> update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        return ApiResponse.of(senders.update(id, r.version(), r.name(), r.replyTo()));
    }

    @PostMapping("/{id}/default")
    @RequiresPermission("deliverability.sender.update")
    @Operation(summary = "Make a sender the default")
    public ApiResponse<SenderView> makeDefault(@PathVariable UUID id) {
        return ApiResponse.of(senders.makeDefault(id));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("deliverability.sender.delete")
    @Operation(summary = "Delete a sender (the default only when it is the last one)")
    public void delete(@PathVariable UUID id) {
        senders.delete(id);
    }
}
