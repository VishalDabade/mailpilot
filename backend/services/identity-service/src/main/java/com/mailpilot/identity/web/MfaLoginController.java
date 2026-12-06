package com.mailpilot.identity.web;

import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.error.ApiException;
import com.mailpilot.identity.account.application.SignInRecorder;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.mfa.application.MfaService;
import com.mailpilot.identity.mfa.application.MfaService.Check;
import com.mailpilot.identity.mfa.application.MfaService.Enrollment;
import com.mailpilot.identity.web.MfaSignIn.Pending;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.Serializable;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Second sign-in step pages: enter a code, or set up the authenticator app when it is required. */
@Controller
public class MfaLoginController {

    static final String ENROLLMENT = "mp.mfa.enrollment";

    /** Setup in progress, kept server-side in the session so a wrong code can be retried on the same QR. */
    record SetupState(String secret, String otpauthUri, String qrCode) implements Serializable {}

    private final MfaSignIn signIn;
    private final MfaService mfa;
    private final SignInRecorder recorder;
    private final UserAccountRepository accounts;

    public MfaLoginController(
            MfaSignIn signIn, MfaService mfa, SignInRecorder recorder, UserAccountRepository accounts) {
        this.signIn = signIn;
        this.mfa = mfa;
        this.recorder = recorder;
        this.accounts = accounts;
    }

    // ---- enter a code --------------------------------------------------------------------------------

    @GetMapping("/login/mfa")
    public String codePage(HttpServletRequest request, HttpServletResponse response, Model model) {
        noStore(response);
        Optional<Pending> pending = signIn.pending(request).filter(p -> !p.setup());
        if (pending.isEmpty() || !mfa.available()) {
            return "redirect:/login?expired";
        }
        return "mfa-code";
    }

    @PostMapping("/login/mfa")
    public String verify(
            @RequestParam(required = false) String code,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model)
            throws java.io.IOException {
        noStore(response);
        Optional<Pending> pending = signIn.pending(request).filter(p -> !p.setup());
        if (pending.isEmpty() || !mfa.available()) {
            return "redirect:/login?expired";
        }
        Pending p = pending.get();
        Check check = mfa.verify(p.userId(), code);
        if (check == Check.WRONG) {
            if (recorder.mfaFailed(p.userId())) {
                signIn.cancel(request);
                return "redirect:/login?error";
            }
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            model.addAttribute(
                    "error", "That code is not correct. Use the current code from your app, or a recovery code.");
            return "mfa-code";
        }
        recorder.mfaPassed(p.userId());
        return signIn.complete(request, response, p)
                .map(target -> "redirect:" + target)
                .orElse("redirect:/login?error");
    }

    // ---- required setup ------------------------------------------------------------------------------

    @GetMapping("/login/mfa/setup")
    public String setupPage(HttpServletRequest request, HttpServletResponse response, Model model) {
        noStore(response);
        Optional<Pending> pending = signIn.pending(request).filter(Pending::setup);
        if (pending.isEmpty() || !mfa.available()) {
            return "redirect:/login?expired";
        }
        SetupState state = state(request).orElseGet(() -> {
            Enrollment e = mfa.startEnrollment(pending.get().userId());
            SetupState s = new SetupState(e.secret(), e.otpauthUri(), e.qrCode());
            request.getSession().setAttribute(ENROLLMENT, s);
            return s;
        });
        return setup(model, state, null);
    }

    @PostMapping("/login/mfa/setup")
    public String confirm(
            @RequestParam(required = false) String code,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {
        noStore(response);
        Optional<Pending> pending = signIn.pending(request).filter(Pending::setup);
        Optional<SetupState> state = state(request);
        if (pending.isEmpty() || state.isEmpty() || !mfa.available()) {
            return "redirect:/login?expired";
        }
        Pending p = pending.get();
        UserAccount account = accounts.findById(p.userId()).orElse(null);
        if (account == null) {
            return "redirect:/login?error";
        }
        List<String> codes;
        try (TenantContext.Scope ignored = TenantContext.bind(account.getTenantId(), null, account.getId())) {
            codes = mfa.confirmEnrollment(p.userId(), code);
        } catch (ApiException wrong) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            return setup(model, state.get(), wrong.getMessage());
        }
        request.getSession().removeAttribute(ENROLLMENT);
        recorder.mfaPassed(p.userId());
        Optional<String> target = signIn.complete(request, response, p);
        if (target.isEmpty()) {
            return "redirect:/login?error";
        }
        model.addAttribute("codes", codes);
        model.addAttribute("continueUrl", target.get());
        return "mfa-recovery-codes";
    }

    @PostMapping("/login/mfa/cancel")
    public String cancel(HttpServletRequest request) {
        signIn.cancel(request);
        request.getSession().removeAttribute(ENROLLMENT);
        return "redirect:/login";
    }

    private static Optional<SetupState> state(HttpServletRequest request) {
        var session = request.getSession(false);
        return session != null && session.getAttribute(ENROLLMENT) instanceof SetupState s
                ? Optional.of(s)
                : Optional.empty();
    }

    private static String setup(Model model, SetupState state, String error) {
        model.addAttribute("qrCode", state.qrCode());
        model.addAttribute("secret", groups(state.secret()));
        model.addAttribute("error", error);
        return "mfa-setup";
    }

    /** "ABCD EFGH ..." is easier to type into an app than one long string. */
    static String groups(String secret) {
        return secret.replaceAll("(.{4})(?!$)", "$1 ");
    }

    private static void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
    }
}
