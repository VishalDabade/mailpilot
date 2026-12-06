package com.mailpilot.identity.web;

import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.identity.account.application.AccountUserDetailsService;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.config.IdentityProperties;
import com.mailpilot.identity.mfa.application.MfaService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.Serializable;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

/**
 * The second sign-in step (plan 9.1). After a correct password, people with two-step sign-in are not
 * signed in yet: the session only remembers who passed the password ({@link Pending}, 5 minutes) and
 * the browser goes to {@code /login/mfa} (or {@code /login/mfa/setup} when it is required but not set
 * up). Only a correct code completes the sign-in, with the {@code otp} method recorded for the token.
 */
@Component
public class MfaSignIn implements AuthenticationSuccessHandler {

    static final String PENDING = "mp.mfa.pending";
    static final Duration PENDING_FOR = Duration.ofMinutes(5);

    /** Who passed the password step; {@code continueUrl} overrides the saved authorization request. */
    record Pending(UUID userId, Instant startedAt, boolean setup, String continueUrl) implements Serializable {}

    private final UserAccountRepository accounts;
    private final AccountUserDetailsService userDetails;
    private final MfaService mfa;
    private final Clock clock;
    private final SavedRequestAwareAuthenticationSuccessHandler next =
            new SavedRequestAwareAuthenticationSuccessHandler();
    private final SecurityContextRepository contexts = new HttpSessionSecurityContextRepository();
    private final org.springframework.security.web.savedrequest.RequestCache requests =
            new org.springframework.security.web.savedrequest.HttpSessionRequestCache();
    private final String home;

    public MfaSignIn(
            UserAccountRepository accounts,
            AccountUserDetailsService userDetails,
            MfaService mfa,
            Clock clock,
            IdentityProperties properties) {
        this.accounts = accounts;
        this.userDetails = userDetails;
        this.mfa = mfa;
        this.clock = clock;
        this.home = properties.webOrigin() + "/";
        next.setDefaultTargetUrl(home);
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response, Authentication auth)
            throws IOException, jakarta.servlet.ServletException {
        Optional<UserAccount> account = accounts.findById(UUID.fromString(auth.getName()));
        String step = account.map(this::secondStep).orElse(null);
        if (step == null) {
            next.onAuthenticationSuccess(request, response, auth);
            return;
        }
        // Undo the password-only sign-in: the session must not count as signed in yet.
        SecurityContextHolder.clearContext();
        request.getSession().removeAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        startPending(request, account.get().getId(), step.endsWith("setup"), null);
        response.sendRedirect(request.getContextPath() + step);
    }

    /** {@code /login/mfa}, {@code /login/mfa/setup} or null when no second step is needed. */
    String secondStep(UserAccount account) {
        if (!mfa.available()) {
            return null; // switched off until the project end
        }
        if (mfa.isEnabled(account.getId())) {
            return "/login/mfa";
        }
        try (TenantContext.Scope ignored = TenantContext.bind(account.getTenantId(), null, account.getId())) {
            return mfa.isRequired(account) ? "/login/mfa/setup" : null;
        }
    }

    void startPending(HttpServletRequest request, UUID userId, boolean setup, String continueUrl) {
        request.getSession(true).setAttribute(PENDING, new Pending(userId, clock.instant(), setup, continueUrl));
    }

    /** The pending person, if the password step was passed less than 5 minutes ago. */
    Optional<Pending> pending(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null || !(session.getAttribute(PENDING) instanceof Pending p)) {
            return Optional.empty();
        }
        if (p.startedAt().plus(PENDING_FOR).isBefore(clock.instant())) {
            session.removeAttribute(PENDING);
            return Optional.empty();
        }
        return Optional.of(p);
    }

    void cancel(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.removeAttribute(PENDING);
        }
    }

    /**
     * Completes the sign-in after a correct code and returns where the browser goes next (the saved
     * authorization request, else the app). Empty when the account can no longer sign in.
     */
    Optional<String> complete(HttpServletRequest request, HttpServletResponse response, Pending pending) {
        cancel(request);
        UserAccount account = accounts.findById(pending.userId()).orElse(null);
        if (account == null) {
            return Optional.empty();
        }
        UserDetails user = userDetails.loadUserByUsername(account.getEmail());
        if (!user.isEnabled() || !user.isAccountNonLocked()) {
            return Optional.empty();
        }
        List<GrantedAuthority> authorities = new ArrayList<>(user.getAuthorities());
        authorities.add(new SimpleGrantedAuthority(MfaService.OTP_AUTHORITY));
        request.changeSessionId(); // a new session id for the signed-in session
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        UsernamePasswordAuthenticationToken signedIn =
                UsernamePasswordAuthenticationToken.authenticated(user, null, authorities);
        // Like a password sign-in: the details carry the session id that keys this session (3.3).
        signedIn.setDetails(new org.springframework.security.web.authentication.WebAuthenticationDetails(request));
        context.setAuthentication(signedIn);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        if (pending.continueUrl() != null) {
            return Optional.of(pending.continueUrl());
        }
        var saved = requests.getRequest(request, response);
        requests.removeRequest(request, response);
        return Optional.of(saved != null ? saved.getRedirectUrl() : home);
    }
}
