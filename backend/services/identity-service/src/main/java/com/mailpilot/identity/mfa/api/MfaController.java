package com.mailpilot.identity.mfa.api;

import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.identity.mfa.application.MfaService;
import com.mailpilot.identity.mfa.application.MfaService.Enrollment;
import com.mailpilot.identity.mfa.application.MfaService.Status;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The signed-in person's own two-step sign-in (plan 10.2) and the company rule. Turning it off and new
 * recovery codes need a current code from the app.
 */
@RestController
@RequestMapping("/api/v1/identity")
public class MfaController {

    private final MfaService mfa;

    public MfaController(MfaService mfa) {
        this.mfa = mfa;
    }

    @GetMapping("/me/mfa")
    public ApiResponse<Status> status() {
        return ApiResponse.of(mfa.status(MailPilotSecurity.currentUser().userId()));
    }

    @PostMapping("/me/mfa/totp:enroll")
    public ApiResponse<Enrollment> enroll() {
        return ApiResponse.of(
                mfa.startEnrollment(MailPilotSecurity.currentUser().userId()));
    }

    @PostMapping("/me/mfa/totp:confirm")
    public ApiResponse<RecoveryCodes> confirm(@Valid @RequestBody CodeRequest request) {
        return ApiResponse.of(new RecoveryCodes(
                mfa.confirmEnrollment(MailPilotSecurity.currentUser().userId(), request.code())));
    }

    @PostMapping("/me/mfa/recovery-codes:regenerate")
    public ApiResponse<RecoveryCodes> regenerate(@Valid @RequestBody CodeRequest request) {
        return ApiResponse.of(new RecoveryCodes(
                mfa.regenerateRecoveryCodes(MailPilotSecurity.currentUser().userId(), request.code())));
    }

    @PostMapping("/me/mfa:disable")
    public ResponseEntity<Void> disable(@Valid @RequestBody CodeRequest request) {
        mfa.disable(MailPilotSecurity.currentUser().userId(), request.code());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/security-policy")
    @RequiresPermission("security.view")
    public ApiResponse<SecurityPolicy> policy() {
        return ApiResponse.of(new SecurityPolicy(
                mfa.companyRequiresMfa(MailPilotSecurity.currentUser().tenantId())));
    }

    @PutMapping("/security-policy")
    @RequiresPermission("security.manage")
    public ApiResponse<SecurityPolicy> updatePolicy(@Valid @RequestBody SecurityPolicy request) {
        var me = MailPilotSecurity.currentUser();
        mfa.setCompanyRequiresMfa(me.tenantId(), request.mfaRequired(), me.userId());
        return ApiResponse.of(request);
    }

    public record CodeRequest(@NotBlank(message = "Enter the code from your app.") @Size(max = 20) String code) {}

    public record RecoveryCodes(List<String> recoveryCodes) {}

    public record SecurityPolicy(@NotNull Boolean mfaRequired) {}
}
