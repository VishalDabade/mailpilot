package com.mailpilot.identity.authserver.infrastructure;

import com.mailpilot.identity.account.application.AccountService;
import com.mailpilot.identity.account.application.InvitationProperties;
import com.mailpilot.identity.account.application.SignInHistory;
import com.mailpilot.identity.account.application.SignInHistory.Origin;
import com.mailpilot.identity.account.domain.SignInEvent.Outcome;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;

/**
 * The pages of identity-service: sign in, accept an invitation, forgot password (public), and change
 * password (signed in). People sign in with email and password; the principal's name is the user id,
 * which becomes the token's {@code sub}.
 */
@Configuration(proxyBeanMethods = false)
public class LoginConfig {

    private static final Logger log = LoggerFactory.getLogger(LoginConfig.class);

    @Bean
    @Order(2)
    public SecurityFilterChain loginChain(
            HttpSecurity http,
            AccountService accounts,
            SignInHistory history,
            IdentityProperties props,
            InvitationProperties app)
            throws Exception {
        SavedRequestAwareAuthenticationSuccessHandler continueToApp =
                new SavedRequestAwareAuthenticationSuccessHandler();
        // Signing in without a pending app request (e.g. /login opened directly) continues to the web
        // app, which then completes its own sign-in silently.
        continueToApp.setDefaultTargetUrl(app.appUrl().toString());
        SimpleUrlAuthenticationFailureHandler backToForm = new SimpleUrlAuthenticationFailureHandler("/login?error");
        IdentityProperties.Lockout lockout = props.lockout();

        http.securityMatcher(
                        "/login",
                        "/logout",
                        "/error",
                        "/invite",
                        "/forgot-password",
                        "/reset-password",
                        PasswordChangeRequiredFilter.CHANGE_PASSWORD_PAGE)
                .authorizeHttpRequests(auth -> auth.requestMatchers(PasswordChangeRequiredFilter.CHANGE_PASSWORD_PAGE)
                        .authenticated()
                        .anyRequest()
                        .permitAll())
                .formLogin(form -> form.loginPage("/login")
                        .successHandler((request, response, authentication) -> {
                            if (authentication.getPrincipal() instanceof UserDetails user) {
                                UUID userId = UUID.fromString(user.getUsername());
                                accounts.recordSuccessfulLogin(userId);
                                quietly(() -> history.succeeded(userId, origin(request)));
                                if (accounts.mustChangePassword(userId)) {
                                    // the app's authorization request stays saved and continues after the change
                                    response.sendRedirect(request.getContextPath()
                                            + PasswordChangeRequiredFilter.CHANGE_PASSWORD_PAGE);
                                    return;
                                }
                            }
                            continueToApp.onAuthenticationSuccess(request, response, authentication);
                        })
                        .failureHandler((request, response, exception) -> {
                            if (exception instanceof BadCredentialsException) {
                                accounts.recordFailedLogin(
                                        username(request), lockout.maxAttempts(), lockout.duration());
                            }
                            Outcome outcome = outcome(exception);
                            if (outcome != null) {
                                quietly(() -> history.failed(username(request), outcome, origin(request)));
                            }
                            backToForm.onAuthenticationFailure(request, response, exception);
                        })
                        .permitAll())
                .logout(logout -> logout.addLogoutHandler(AuthorizationServerConfig.recordSignOut(history))
                        .logoutSuccessUrl("/login?logout"))
                // The pages put the CSRF token in their forms while rendering, when the response may
                // already be committed: load it (and the session) up front, not on first use.
                .csrf(csrf -> csrf.csrfTokenRequestHandler(eagerCsrfToken()));
        return http.build();
    }

    private static XorCsrfTokenRequestAttributeHandler eagerCsrfToken() {
        XorCsrfTokenRequestAttributeHandler handler = new XorCsrfTokenRequestAttributeHandler();
        handler.setCsrfRequestAttributeName(null);
        return handler;
    }

    /** Email → account. Unknown emails and wrong passwords answer the same (no account discovery). */
    @Bean
    public UserDetailsService userDetailsService(AccountService accounts) {
        return email -> accounts.findForLogin(email)
                .map(a -> User.withUsername(a.id().toString())
                        .password(a.passwordHash() == null ? "" : a.passwordHash())
                        .disabled(!a.enabled())
                        .accountLocked(a.locked())
                        .authorities(List.of())
                        .build())
                .orElseThrow(() -> new UsernameNotFoundException("No account"));
    }

    /** {bcrypt} by default; the prefix allows a stronger algorithm later without resetting passwords. */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /** The history never stands in the way of signing in or out. */
    static void quietly(Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            log.warn("The sign-in history could not be written", e);
        }
    }

    static Origin origin(HttpServletRequest request) {
        return new Origin(request.getRemoteAddr(), request.getHeader("User-Agent"));
    }

    private static Outcome outcome(AuthenticationException e) {
        if (e instanceof BadCredentialsException) {
            return Outcome.WRONG_PASSWORD;
        }
        if (e instanceof LockedException) {
            return Outcome.LOCKED;
        }
        return e instanceof DisabledException ? Outcome.DISABLED : null;
    }

    private static String username(HttpServletRequest request) {
        String value = request.getParameter("username");
        return value == null ? "" : value;
    }
}
