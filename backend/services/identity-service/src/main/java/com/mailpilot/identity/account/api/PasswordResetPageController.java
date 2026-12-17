package com.mailpilot.identity.account.api;

import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.identity.account.application.InvitationProperties;
import com.mailpilot.identity.account.application.PasswordResetService;
import com.mailpilot.identity.account.application.PasswordResetService.InvalidResetLinkException;
import com.mailpilot.identity.account.application.PasswordResetService.ResetPreview;
import jakarta.servlet.http.HttpServletResponse;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Forgot password pages, served by identity-service like the sign-in and set-password pages, so the
 * token and the new password only travel between the browser and identity-service (CSRF-protected).
 */
@Controller
public class PasswordResetPageController {

    private static final DateTimeFormatter EXPIRY_FORMAT = DateTimeFormatter.ofPattern(
                    "d MMM yyyy, HH:mm 'UTC'", Locale.ENGLISH)
            .withZone(ZoneOffset.UTC);

    private final PasswordResetService resets;
    private final InvitationProperties app;

    public PasswordResetPageController(PasswordResetService resets, InvitationProperties app) {
        this.resets = resets;
        this.app = app;
    }

    @GetMapping("/forgot-password")
    public String askForEmail(HttpServletResponse response) {
        noStore(response);
        return "forgot-password";
    }

    /** Same answer whether or not the email has an account (no account discovery). */
    @PostMapping("/forgot-password")
    public String sendLink(@RequestParam(required = false) String email, Model model, HttpServletResponse response) {
        noStore(response);
        String value = email == null ? "" : email.trim();
        if (value.isEmpty() || value.length() > 254 || !value.contains("@")) {
            model.addAttribute("error", "Enter the email address you sign in with.");
            model.addAttribute("email", value);
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            return "forgot-password";
        }
        resets.request(value);
        return "redirect:/forgot-password?sent";
    }

    @GetMapping("/reset-password")
    public String chooseNew(@RequestParam(required = false) String token, Model model, HttpServletResponse response) {
        noStore(response);
        try {
            return form(resets.preview(token), token, List.of(), model);
        } catch (InvalidResetLinkException e) {
            return invalid(response, model);
        }
    }

    @PostMapping("/reset-password")
    public String reset(
            @RequestParam(required = false) String token,
            @RequestParam(required = false) String password,
            @RequestParam(required = false) String confirmPassword,
            Model model,
            HttpServletResponse response) {
        noStore(response);
        ResetPreview preview;
        try {
            preview = resets.preview(token);
        } catch (InvalidResetLinkException e) {
            return invalid(response, model);
        }
        List<String> errors;
        if (password == null || !password.equals(confirmPassword)) {
            errors = List.of("The two passwords do not match.");
        } else {
            try {
                resets.reset(token, password);
                return "redirect:/login?reset";
            } catch (InvalidResetLinkException e) {
                return invalid(response, model); // used meanwhile, e.g. in another tab
            } catch (BusinessRuleException e) {
                errors = e.getDetails().stream().map(d -> d.message()).toList();
            }
        }
        response.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
        return form(preview, token, errors, model);
    }

    private static String form(ResetPreview preview, String token, List<String> errors, Model model) {
        model.addAttribute("reset", preview);
        model.addAttribute("expiresText", EXPIRY_FORMAT.format(preview.expiresAt()));
        model.addAttribute("token", token);
        model.addAttribute("errors", errors);
        return "reset-password";
    }

    private String invalid(HttpServletResponse response, Model model) {
        response.setStatus(HttpStatus.GONE.value());
        model.addAttribute("appUrl", app.appUrl().toString());
        return "reset-invalid";
    }

    /** The token may be in the URL: never cache the page or send it on in a Referer header. */
    private static void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", CacheControl.noStore().getHeaderValue());
        response.setHeader("Referrer-Policy", "no-referrer");
    }
}
