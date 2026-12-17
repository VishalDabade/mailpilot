package com.mailpilot.identity.authserver.infrastructure;

import com.mailpilot.identity.account.application.AccountService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Someone who must change their password (the first Super Admin) is sent to the change-password page
 * before the app gets a sign-in code; the authorization request is kept and continues afterwards.
 * A silent renewal ({@code prompt=none}) goes through: the token customizer refuses its token.
 */
class PasswordChangeRequiredFilter extends OncePerRequestFilter {

    static final String CHANGE_PASSWORD_PAGE = "/account/password";

    private final AccountService accounts;
    private final RequestCache requests = new HttpSessionRequestCache();

    PasswordChangeRequiredFilter(AccountService accounts) {
        this.accounts = accounts;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().equals(request.getContextPath() + "/oauth2/authorize")
                || "none".equals(request.getParameter("prompt"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        UUID userId = auth instanceof UsernamePasswordAuthenticationToken && auth.isAuthenticated()
                ? AuthorizationServerConfig.userIdOf(auth)
                : null;
        if (userId != null && accounts.mustChangePassword(userId)) {
            requests.saveRequest(request, response);
            response.sendRedirect(request.getContextPath() + CHANGE_PASSWORD_PAGE);
            return;
        }
        chain.doFilter(request, response);
    }
}
