package com.mailpilot.platform.settings.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.platform.settings.application.CompanyEmailService;
import com.mailpilot.platform.settings.application.CompanyEmailService.Input;
import com.mailpilot.platform.settings.application.CompanyEmailService.View;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The company's email settings (Company Settings): From address and SMTP server for its own emails. */
@RestController
@RequestMapping("/api/v1/platform/company/email")
@Validated
@Tag(name = "Company email", description = "The address and SMTP server for the company's own emails")
public class CompanyEmailController {

    private final CompanyEmailService email;

    public CompanyEmailController(CompanyEmailService email) {
        this.email = email;
    }

    @GetMapping
    @RequiresPermission("settings.company.view")
    @Operation(summary = "The company email settings (never the password)")
    public ApiResponse<View> get() {
        return ApiResponse.of(email.get());
    }

    /** {@code password}: empty keeps the saved one. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record EmailRequest(
            @NotNull @PositiveOrZero Long version,
            boolean enabled,
            @Size(max = 400) String fromEmail,
            @Size(max = 200) String fromName,
            @Size(max = 400) String replyTo,
            @Size(max = 300) String host,
            Integer port,
            @Size(max = 20) String security,
            @Size(max = 400) String username,
            @Size(max = 600) String password,
            boolean clearPassword) {}

    @PutMapping
    @RequiresPermission("settings.company.update")
    @Operation(summary = "Change the company email settings; invitations and notifications use them when on")
    public ApiResponse<View> update(@Valid @RequestBody EmailRequest r) {
        return ApiResponse.of(email.update(
                r.version(),
                new Input(
                        r.enabled(),
                        r.fromEmail(),
                        r.fromName(),
                        r.replyTo(),
                        r.host(),
                        r.port(),
                        r.security(),
                        r.username(),
                        r.password(),
                        r.clearPassword())));
    }

    @PostMapping("/test")
    @RequiresPermission("settings.company.update")
    @Operation(summary = "Send a test email to yourself with the saved settings")
    public ApiResponse<View> test() {
        return ApiResponse.of(email.test());
    }
}
