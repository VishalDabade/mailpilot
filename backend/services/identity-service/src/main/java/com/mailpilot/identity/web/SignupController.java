package com.mailpilot.identity.web;

import com.mailpilot.identity.account.application.CaptchaVerifier;
import com.mailpilot.identity.account.application.EmailVerificationService;
import com.mailpilot.identity.account.application.SignupService;
import com.mailpilot.identity.account.application.SignupService.SignupRequest;
import com.mailpilot.identity.account.application.SignupThrottle;
import com.mailpilot.identity.config.IdentityProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Public sign-up and email verification pages (plan 3.1). Server-rendered like the login page. */
@Controller
public class SignupController {

    private final SignupService signups;
    private final EmailVerificationService verification;
    private final SignupThrottle throttle;
    private final CaptchaVerifier captcha;
    private final IdentityProperties properties;

    public SignupController(
            SignupService signups,
            EmailVerificationService verification,
            SignupThrottle throttle,
            CaptchaVerifier captcha,
            IdentityProperties properties) {
        this.signups = signups;
        this.verification = verification;
        this.throttle = throttle;
        this.captcha = captcha;
        this.properties = properties;
    }

    /** Form fields; Spring binds them by name. */
    public static class SignupForm {
        private String name;
        private String email;
        private String companyName;
        private String password;
        private boolean acceptedTerms;
        private String timeZone;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getEmail() {
            return email;
        }

        public void setEmail(String email) {
            this.email = email;
        }

        public String getCompanyName() {
            return companyName;
        }

        public void setCompanyName(String companyName) {
            this.companyName = companyName;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public boolean isAcceptedTerms() {
            return acceptedTerms;
        }

        public void setAcceptedTerms(boolean acceptedTerms) {
            this.acceptedTerms = acceptedTerms;
        }

        public String getTimeZone() {
            return timeZone;
        }

        public void setTimeZone(String timeZone) {
            this.timeZone = timeZone;
        }

        SignupRequest toRequest() {
            return new SignupRequest(name, email, companyName, password, acceptedTerms, timeZone);
        }
    }

    @GetMapping("/signup")
    public String signupPage(Model model, HttpServletResponse response) {
        noStore(response);
        return page(model, new SignupForm(), Map.of());
    }

    @PostMapping("/signup")
    public String signup(
            @ModelAttribute SignupForm form,
            @RequestParam(name = CaptchaVerifier.RESPONSE_FIELD, required = false) String captchaResponse,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {
        noStore(response);
        if (!throttle.tryAcquire(request.getRemoteAddr())) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            model.addAttribute("throttled", true);
            return page(model, form, Map.of());
        }
        Map<String, String> errors = new java.util.LinkedHashMap<>(signups.validate(form.toRequest()));
        if (errors.isEmpty() && !captcha.verify(captchaResponse, request.getRemoteAddr())) {
            errors.put("captcha", "Confirm that you are not a robot.");
        }
        if (!errors.isEmpty()) {
            form.setPassword(null); // never echo a password back into the page
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            return page(model, form, errors);
        }
        signups.signUp(form.toRequest());
        return checkEmail(model, form.getEmail().strip(), false);
    }

    @GetMapping("/verify-email")
    public String verify(@RequestParam(required = false) String token, Model model, HttpServletResponse response) {
        noStore(response);
        response.setHeader("Referrer-Policy", "no-referrer"); // the URL carries the token
        model.addAttribute("outcome", verification.verify(token).name());
        common(model);
        return "verify-result";
    }

    @GetMapping("/verify-email/resend")
    public String resendPage(Model model) {
        common(model);
        return "resend-verification";
    }

    @PostMapping("/verify-email/resend")
    public String resend(
            @RequestParam(required = false) String email,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {
        noStore(response);
        if (!throttle.tryAcquire(request.getRemoteAddr())) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            model.addAttribute("throttled", true);
            common(model);
            return "resend-verification";
        }
        if (email == null || email.isBlank() || email.length() > 254) {
            common(model);
            return "resend-verification";
        }
        verification.resend(email.strip());
        return checkEmail(model, email.strip(), true);
    }

    private String page(Model model, SignupForm form, Map<String, String> errors) {
        model.addAttribute("form", form);
        model.addAttribute("errors", errors);
        model.addAttribute("trialDays", 14);
        model.addAttribute("captchaEnabled", captcha.enabled());
        common(model);
        return "signup";
    }

    private String checkEmail(Model model, String email, boolean resent) {
        model.addAttribute("email", email);
        model.addAttribute("resent", resent);
        common(model);
        return "check-email";
    }

    private void common(Model model) {
        model.addAttribute("webOrigin", properties.webOrigin());
        model.addAttribute("ttlHours", properties.emailVerificationTtl().toHours());
    }

    private static void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }
}
