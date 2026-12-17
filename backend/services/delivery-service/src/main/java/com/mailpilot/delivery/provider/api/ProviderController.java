package com.mailpilot.delivery.provider.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.delivery.provider.application.ProviderService;
import com.mailpilot.delivery.provider.application.ProviderViews.ProviderInput;
import com.mailpilot.delivery.provider.application.ProviderViews.ProviderView;
import com.mailpilot.delivery.provider.application.ProviderViews.TestResult;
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

/** Email providers (D-02): SMTP servers (and Amazon SES through SMTP) campaigns are sent through. */
@RestController
@RequestMapping("/api/v1/delivery/providers")
@Validated
@Tag(name = "Email providers", description = "SMTP servers and Amazon SES")
public class ProviderController {

    private final ProviderService providers;

    public ProviderController(ProviderService providers) {
        this.providers = providers;
    }

    /**
     * {@code kind} SMTP or AMAZON_SES. SMTP: host, port, security (NONE, STARTTLS, SSL). Amazon SES: region
     * (host and port follow from it). {@code password}: empty keeps the saved one when editing.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record ProviderRequest(
            @Size(max = 200) String name,
            @NotNull String kind,
            @Size(max = 300) String host,
            Integer port,
            String security,
            @Size(max = 30) String region,
            @Size(max = 400) String username,
            @Size(max = 600) String password,
            boolean clearPassword,
            Integer perSecond,
            Integer perHour,
            Integer perDay) {

        ProviderInput input() {
            return new ProviderInput(
                    name,
                    kind,
                    host,
                    port,
                    security,
                    region,
                    username,
                    password,
                    clearPassword,
                    perSecond,
                    perHour,
                    perDay);
        }
    }

    public record UpdateRequest(@NotNull @PositiveOrZero Long version, @NotNull @Valid ProviderRequest provider) {}

    public record EnableRequest(@NotNull Boolean enabled) {}

    @GetMapping
    @RequiresPermission("deliverability.provider.view")
    @Operation(summary = "All email providers by name (passwords are never returned)")
    public ApiResponse<List<ProviderView>> list() {
        return ApiResponse.of(providers.list());
    }

    @GetMapping("/{id}")
    @RequiresPermission("deliverability.provider.view")
    @Operation(summary = "One email provider")
    public ApiResponse<ProviderView> get(@PathVariable UUID id) {
        return ApiResponse.of(providers.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("deliverability.provider.create")
    @Operation(summary = "Add a provider; the first becomes the default")
    public ApiResponse<ProviderView> create(@Valid @RequestBody ProviderRequest r) {
        return ApiResponse.of(providers.create(r.input()));
    }

    @PutMapping("/{id}")
    @RequiresPermission("deliverability.provider.update")
    @Operation(summary = "Change a provider; changing how to connect forgets the last test")
    public ApiResponse<ProviderView> update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        return ApiResponse.of(providers.update(id, r.version(), r.provider().input()));
    }

    @PostMapping("/{id}/default")
    @RequiresPermission("deliverability.provider.update")
    @Operation(summary = "Make a provider the default")
    public ApiResponse<ProviderView> makeDefault(@PathVariable UUID id) {
        return ApiResponse.of(providers.makeDefault(id));
    }

    @PutMapping("/{id}/enabled")
    @RequiresPermission("deliverability.provider.update")
    @Operation(summary = "Turn a provider on or off (not the default)")
    public ApiResponse<ProviderView> enable(@PathVariable UUID id, @Valid @RequestBody EnableRequest r) {
        return ApiResponse.of(providers.enable(id, r.enabled()));
    }

    @PostMapping("/{id}/test")
    @RequiresPermission("deliverability.provider.update")
    @Operation(summary = "Connect and sign in now; the result is kept with the provider")
    public ApiResponse<TestResult> test(@PathVariable UUID id) {
        return ApiResponse.of(providers.test(id));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission("deliverability.provider.delete")
    @Operation(summary = "Delete a provider (the default only when it is the last one)")
    public void delete(@PathVariable UUID id) {
        providers.delete(id);
    }
}
