package com.mailpilot.delivery.provider.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.delivery.provider.application.ProviderViews.TestEmailInput;
import com.mailpilot.delivery.provider.application.ProviderViews.TestEmailSent;
import com.mailpilot.delivery.provider.application.TestEmailService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Test emails (D-02): send an email now to a few addresses, through a provider. */
@RestController
@RequestMapping("/api/v1/delivery/test-emails")
@Validated
@Tag(name = "Test emails", description = "Send an email to yourself before sending it to contacts")
public class TestEmailController {

    private final TestEmailService tests;

    public TestEmailController(TestEmailService tests) {
        this.tests = tests;
    }

    /** {@code providerId}: null sends through the default provider. At most 5 addresses; HTML at most 1 MB. */
    public record TestEmailRequest(
            UUID providerId,
            UUID senderId,
            @Size(max = 400) String fromEmail,
            @Size(max = 200) String fromName,
            @Size(max = 400) String replyTo,
            @Size(max = 20) List<@Size(max = 400) String> to,
            @Size(max = 400) String subject,
            @Size(max = TestEmailService.MAX_HTML_BYTES) String html) {}

    @PostMapping
    @RequiresPermission("design.template.test")
    @Operation(summary = "Send a test email now (\"[Test]\" is put before the subject)")
    public ApiResponse<TestEmailSent> send(@Valid @RequestBody TestEmailRequest r) {
        return ApiResponse.of(tests.send(new TestEmailInput(
                r.providerId(),
                r.senderId(),
                r.fromEmail(),
                r.fromName(),
                r.replyTo(),
                r.to(),
                r.subject(),
                r.html())));
    }
}
