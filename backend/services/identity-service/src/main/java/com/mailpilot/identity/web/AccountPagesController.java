package com.mailpilot.identity.web;

import com.mailpilot.identity.account.application.AccountUserDetailsService;
import com.mailpilot.identity.account.application.InvitationService;
import com.mailpilot.identity.account.application.InvitationService.AcceptResult;
import com.mailpilot.identity.account.application.InvitationService.Lookup;
import com.mailpilot.identity.account.application.PasswordResetService;
import com.mailpilot.identity.account.application.PasswordResetService.ResetResult;
import com.mailpilot.identity.account.application.SignupThrottle;
import com.mailpilot.identity.config.IdentityProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Public pages for accepting an invitation and resetting a forgotten password (plan 4.1, 9.1). */
@Controller
public class AccountPagesController {

    private final InvitationService invitations;
    private final PasswordResetService resets;
    private final AccountUserDetailsService userDetails;
    private final SignupThrottle throttle;
    private final IdentityProperties properties;
    private final MfaSignIn mfaSignIn;
    private final com.mailpilot.identity.account.domain.UserAccountRepository accounts;
    private final SecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

    public AccountPagesController(
            InvitationService invitations,
            PasswordResetService resets,
            AccountUserDetailsService userDetails,
            SignupThrottle throttle,
            IdentityProperties properties,
            MfaSignIn mfaSignIn,
            com.mailpilot.identity.account.domain.UserAccountRepository accounts) {
        this.mfaSignIn = mfaSignIn;
        this.accounts = accounts;
        this.invitations = invitations;
        this.resets = resets;
        this.userDetails = userDetails;
        this.throttle = throttle;
        this.properties = properties;
    }

    // ---- invitation --------------------------------------------------------------------------------

    @GetMapping("/invite")
    public String invitePage(@RequestParam(required = false) String token, Model model, HttpServletResponse response) {
        tokenPage(response);
        Lookup found = invitations.lookup(token);
        return invite(model, found, token, found.name(), Map.of());
    }

    @PostMapping("/invite")
    public String accept(
            @RequestParam(required = false) String token,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String password,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {
        tokenPage(response);
        if (!throttle.tryAcquire(request.getRemoteAddr())) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            model.addAttribute("throttled", true);
            return invite(model, invitations.lookup(token), token, name, Map.of());
        }
        AcceptResult result;
        try {
            result = invitations.accept(token, name, password);
        } catch (IllegalStateException alreadyUsed) {
            return invite(model, invitations.lookup(token), token, name, Map.of());
        }
        if (!result.errors().isEmpty()) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            return invite(model, invitations.lookup(token), token, name, result.errors());
        }
        if (result.accepted() == null) {
            return invite(model, invitations.lookup(token), token, name, Map.of());
        }
        var account = accounts.findById(result.accepted().userId()).orElse(null);
        // Platform staff land in the console; company people in the app.
        boolean platform = account != null && account.getUserType() == com.mailpilot.common.security.UserType.PLATFORM;
        String welcome = properties.webOrigin() + (platform ? "/platform?welcome" : "/?welcome");
        String secondStep = account == null ? null : mfaSignIn.secondStep(account);
        if (secondStep != null) {
            // The company requires two-step sign-in: set it up before the app opens.
            mfaSignIn.startPending(request, account.getId(), true, welcome);
            return "redirect:" + secondStep;
        }
        if (!signIn(result.accepted().email(), request, response)) {
            return "redirect:/login";
        }
        return "redirect:" + welcome;
    }

    private String invite(Model model, Lookup found, String token, String name, Map<String, String> errors) {
        model.addAttribute("status", found.status().name());
        model.addAttribute("email", found.email());
        model.addAttribute("name", name);
        model.addAttribute("token", found.status() == InvitationService.Status.VALID ? token : null);
        model.addAttribute("errors", errors);
        common(model);
        return "invite";
    }

    /** Signs the person in right after they chose a password, so the app opens without a second login. */
    private boolean signIn(String email, HttpServletRequest request, HttpServletResponse response) {
        UserDetails user = userDetails.loadUserByUsername(email);
        if (!user.isEnabled() || !user.isAccountNonLocked()) {
            return false;
        }
        request.getSession(true);
        request.changeSessionId(); // no session fixation across the sign-in
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities()));
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        return true;
    }

    // ---- forgot / reset password -------------------------------------------------------------------

    @GetMapping("/forgot-password")
    public String forgotPage(Model model, HttpServletResponse response) {
        noStore(response);
        common(model);
        return "forgot-password";
    }

    @PostMapping("/forgot-password")
    public String forgot(
            @RequestParam(required = false) String email,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {
        noStore(response);
        common(model);
        if (!throttle.tryAcquire(request.getRemoteAddr())) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            model.addAttribute("throttled", true);
            return "forgot-password";
        }
        if (email == null || email.isBlank() || email.length() > 254) {
            model.addAttribute("emailError", "Enter your work email.");
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            return "forgot-password";
        }
        resets.request(email.strip());
        // The same answer whether or not the address has an account.
        model.addAttribute("email", email.strip());
        model.addAttribute("sent", true);
        return "forgot-password";
    }

    @GetMapping("/reset-password")
    public String resetPage(@RequestParam(required = false) String token, Model model, HttpServletResponse response) {
        tokenPage(response);
        return reset(model, resets.check(token), token, Map.of());
    }

    @PostMapping("/reset-password")
    public String reset(
            @RequestParam(required = false) String token,
            @RequestParam(required = false) String password,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {
        tokenPage(response);
        if (!throttle.tryAcquire(request.getRemoteAddr())) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            model.addAttribute("throttled", true);
            return reset(model, resets.check(token), token, Map.of());
        }
        ResetResult result = resets.reset(token, password);
        if (!result.errors().isEmpty()) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            return reset(model, result.status(), token, result.errors());
        }
        if (result.status() == PasswordResetService.Status.USED) {
            return "redirect:/login?reset";
        }
        return reset(model, result.status(), token, Map.of());
    }

    private String reset(Model model, PasswordResetService.Status status, String token, Map<String, String> errors) {
        model.addAttribute("status", status.name());
        model.addAttribute("token", status == PasswordResetService.Status.VALID ? token : null);
        model.addAttribute("errors", errors);
        common(model);
        return "reset-password";
    }

    private void common(Model model) {
        model.addAttribute("webOrigin", properties.webOrigin());
        model.addAttribute("resetMinutes", properties.passwordResetTtl().toMinutes());
        model.addAttribute("inviteDays", properties.invitationTtl().toDays());
    }

    private static void tokenPage(HttpServletResponse response) {
        noStore(response);
        response.setHeader("Referrer-Policy", "no-referrer"); // the URL carries the token
    }

    private static void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }
}
