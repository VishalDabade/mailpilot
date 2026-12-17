package com.mailpilot.identity.account.api;

import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.identity.account.application.AccountService;
import com.mailpilot.identity.account.application.AccountService.MeView;
import com.mailpilot.identity.account.application.InvitationProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Change password, on identity-service like the other password pages: the passwords only travel
 * between the browser and identity-service (CSRF-protected form), and the page knows its sign-in
 * session, which stays while every other session of the person ends. Also where the first Super
 * Admin must choose their own password before using MailPilot.
 */
@Controller
@RequestMapping("/account/password")
public class ChangePasswordPageController {

    private final AccountService accounts;
    private final InvitationProperties app;
    private final RequestCache requests = new HttpSessionRequestCache();

    public ChangePasswordPageController(AccountService accounts, InvitationProperties app) {
        this.accounts = accounts;
        this.app = app;
    }

    @GetMapping
    public String show(Principal principal, Model model, HttpServletResponse response) {
        noStore(response);
        return form(UUID.fromString(principal.getName()), List.of(), model);
    }

    @PostMapping
    public String change(
            Principal principal,
            @RequestParam(required = false) String currentPassword,
            @RequestParam(required = false) String password,
            @RequestParam(required = false) String confirmPassword,
            Model model,
            HttpServletRequest request,
            HttpServletResponse response) {
        noStore(response);
        UUID userId = UUID.fromString(principal.getName());
        List<String> errors;
        if (password == null || !password.equals(confirmPassword)) {
            errors = List.of("The two new passwords do not match.");
        } else {
            try {
                boolean required = accounts.mustChangePassword(userId);
                accounts.changePassword(userId, request.getSession().getId(), currentPassword, password);
                // A forced change interrupted the app's sign-in: continue it
                SavedRequest waiting = requests.getRequest(request, response);
                requests.removeRequest(request, response);
                if (required && waiting != null) {
                    return "redirect:" + waiting.getRedirectUrl();
                }
                return "redirect:/account/password?changed";
            } catch (BusinessRuleException e) {
                errors = e.getDetails().stream().map(d -> d.message()).toList();
            }
        }
        response.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
        return form(userId, errors, model);
    }

    private String form(UUID userId, List<String> errors, Model model) {
        MeView me = accounts.me(userId);
        model.addAttribute("account", me);
        model.addAttribute("required", accounts.mustChangePassword(userId));
        model.addAttribute("errors", errors);
        model.addAttribute("appUrl", app.appUrl().toString());
        return "change-password";
    }

    private static void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", CacheControl.noStore().getHeaderValue());
        response.setHeader("Referrer-Policy", "no-referrer");
    }
}
