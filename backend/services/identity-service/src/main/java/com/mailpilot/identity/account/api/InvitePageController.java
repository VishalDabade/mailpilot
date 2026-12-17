package com.mailpilot.identity.account.api;

import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.identity.account.application.AccountService;
import com.mailpilot.identity.account.application.InvitationProperties;
import com.mailpilot.identity.account.application.InvitationService;
import com.mailpilot.identity.account.application.InvitationService.InvalidInvitationException;
import com.mailpilot.identity.account.application.InvitationService.InvitationPreview;
import com.mailpilot.identity.account.application.SignInHistory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * The page an invited user opens from their invitation link: choose a password, then continue to
 * the app already signed in. Served by identity-service (not the web app) so the token and the
 * password only ever travel between the browser and identity-service, in a CSRF-protected form.
 */
@Controller
@RequestMapping("/invite")
public class InvitePageController {

    private final InvitationService invitations;
    private final AccountService accounts;
    private final UserDetailsService userDetails;
    private final InvitationProperties props;
    private final SignInHistory history;
    private final SecurityContextRepository contexts = new HttpSessionSecurityContextRepository();
    private final WebAuthenticationDetailsSource detailsSource = new WebAuthenticationDetailsSource();

    public InvitePageController(
            InvitationService invitations,
            AccountService accounts,
            UserDetailsService userDetails,
            InvitationProperties props,
            SignInHistory history) {
        this.invitations = invitations;
        this.accounts = accounts;
        this.userDetails = userDetails;
        this.props = props;
        this.history = history;
    }

    @GetMapping
    public String show(@RequestParam(required = false) String token, Model model, HttpServletResponse response) {
        noReferrer(response);
        try {
            return form(invitations.preview(token), token, List.of(), model);
        } catch (InvalidInvitationException e) {
            return invalid(response, model);
        }
    }

    private static String form(InvitationPreview preview, String token, List<String> errors, Model model) {
        model.addAttribute("invitation", preview);
        model.addAttribute("expiresText", EXPIRY_FORMAT.format(preview.expiresAt()));
        model.addAttribute("token", token);
        model.addAttribute("errors", errors);
        return "invite";
    }

    private static final DateTimeFormatter EXPIRY_FORMAT = DateTimeFormatter.ofPattern(
                    "d MMM yyyy, HH:mm 'UTC'", Locale.ENGLISH)
            .withZone(ZoneOffset.UTC);

    @PostMapping
    public String accept(
            @RequestParam(required = false) String token,
            @RequestParam(required = false) String password,
            @RequestParam(required = false) String confirmPassword,
            Model model,
            HttpServletRequest request,
            HttpServletResponse response) {
        noReferrer(response);
        InvitationPreview preview;
        try {
            preview = invitations.preview(token);
        } catch (InvalidInvitationException e) {
            return invalid(response, model);
        }
        List<String> errors;
        if (password == null || !password.equals(confirmPassword)) {
            errors = List.of("The two passwords do not match.");
        } else {
            try {
                String email = invitations.accept(token, password);
                signIn(email, request, response);
                return "redirect:"
                        + UriComponentsBuilder.fromUri(props.appUrl())
                                .queryParam("welcome", "1")
                                .build()
                                .toUriString();
            } catch (InvalidInvitationException e) {
                return invalid(response, model); // used meanwhile, e.g. in another tab
            } catch (BusinessRuleException e) {
                errors = e.getDetails().stream().map(d -> d.message()).toList();
            }
        }
        response.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
        return form(preview, token, errors, model);
    }

    /**
     * Starts the identity-service session, exactly as the login form would, so the app's sign-in
     * completes without asking for the password just chosen. Skipped if the account may not log in
     * (e.g. deactivated meanwhile): the user then sees the normal sign-in result.
     */
    private void signIn(String email, HttpServletRequest request, HttpServletResponse response) {
        UserDetails user = userDetails.loadUserByUsername(email);
        if (!user.isEnabled() || !user.isAccountNonLocked()) {
            return;
        }
        // Principal without the password hash: the authorization server stores the principal.
        User principal = (User) User.withUsername(user.getUsername())
                .password("")
                .authorities(user.getAuthorities())
                .build();
        principal.eraseCredentials();
        var authentication =
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        authentication.setDetails(detailsSource.buildDetails(request));

        if (request.getSession(false) != null) {
            request.changeSessionId(); // no session fixation
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        UUID userId = UUID.fromString(user.getUsername());
        accounts.recordSuccessfulLogin(userId);
        history.succeeded(userId, new SignInHistory.Origin(request.getRemoteAddr(), request.getHeader("User-Agent")));
    }

    private String invalid(HttpServletResponse response, Model model) {
        response.setStatus(HttpStatus.GONE.value());
        model.addAttribute("appUrl", props.appUrl().toString());
        return "invite-invalid";
    }

    /** The token is in the URL: never send it to other sites in a Referer header. */
    private static void noReferrer(HttpServletResponse response) {
        response.setHeader("Referrer-Policy", "no-referrer");
    }
}
