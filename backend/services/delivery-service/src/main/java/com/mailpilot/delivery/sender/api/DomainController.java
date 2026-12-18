package com.mailpilot.delivery.sender.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.delivery.sender.application.DomainService;
import com.mailpilot.delivery.sender.application.DomainViews.DomainView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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

/** Sending domains (D-01): the DNS records to add, and their checks. */
@RestController
@RequestMapping("/api/v1/delivery/domains")
@Validated
@Tag(name = "Sending domains", description = "Domains emails are sent from, verified by DNS records")
public class DomainController {

    private final DomainService domains;

    public DomainController(DomainService domains) {
        this.domains = domains;
    }

    @GetMapping
    @RequiresPermission("deliverability.domain.view")
    @Operation(summary = "All sending domains by name, with their records and last check")
    public ApiResponse<List<DomainView>> list() {
        return ApiResponse.of(domains.list());
    }

    @GetMapping("/{id}")
    @RequiresPermission("deliverability.domain.view")
    @Operation(summary = "One sending domain")
    public ApiResponse<DomainView> get(@PathVariable UUID id) {
        return ApiResponse.of(domains.get(id));
    }

    public record AddRequest(@Size(max = 300) String name) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("deliverability.domain.create")
    @Operation(summary = "Add a domain; MailPilot makes its ownership token and DKIM key")
    public ApiResponse<DomainView> add(@Valid @RequestBody AddRequest r) {
        return ApiResponse.of(domains.add(r.name()));
    }

    @PostMapping("/{id}/check")
    @RequiresPermission("deliverability.domain.view")
    @Operation(summary = "Read the domain's DNS records now (also done every day)")
    public ApiResponse<DomainView> check(@PathVariable UUID id) {
        return ApiResponse.of(domains.check(id));
    }

    public record SelectorRequest(@Size(max = 100) String selector) {}

    @PutMapping("/{id}/dkim-selector")
    @RequiresPermission("deliverability.domain.create")
    @Operation(
            summary = "The DKIM selector name your email provider gives (empty clears it); checks the domain again",
            description = "For providers whose DKIM names differ per account, such as Amazon SES")
    public ApiResponse<DomainView> dkimSelector(@PathVariable UUID id, @Valid @RequestBody SelectorRequest r) {
        return ApiResponse.of(domains.setDkimSelector(id, r.selector()));
    }

    public record ProviderRequest(UUID providerId) {}

    @PutMapping("/{id}/provider")
    @RequiresPermission("deliverability.domain.create")
    @Operation(
            summary = "The email provider this domain's emails go through; empty: the default provider",
            description = "Campaigns and test emails from senders on the domain go through it")
    public ApiResponse<DomainView> provider(@PathVariable UUID id, @RequestBody ProviderRequest r) {
        return ApiResponse.of(domains.sendThrough(id, r.providerId()));
    }

    public record TrackingHostRequest(@Size(max = 253) String host) {}

    @PutMapping("/{id}/tracking-host")
    @RequiresPermission("deliverability.domain.create")
    @Operation(
            summary = "The domain's own tracking host, such as track.example.com (empty clears it); checks the CNAME",
            description = "Open and click links of emails from the domain then use it, once its CNAME is found")
    public ApiResponse<DomainView> trackingHost(@PathVariable UUID id, @RequestBody TrackingHostRequest r) {
        return ApiResponse.of(domains.setTrackingHost(id, r.host()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("deliverability.domain.delete")
    @Operation(summary = "Delete a domain and its DKIM key (not while senders use it)")
    public void delete(@PathVariable UUID id) {
        domains.delete(id);
    }
}
