package com.mailpilot.identity.token;

import com.mailpilot.common.security.UserType;
import com.mailpilot.identity.access.application.AccessClaims;
import com.mailpilot.identity.access.application.AccessResolver;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import com.mailpilot.identity.account.domain.UserStatus;
import com.mailpilot.identity.config.ClientRegistrar;
import com.mailpilot.identity.mfa.application.MfaService;
import com.mailpilot.identity.session.application.SessionRegistry;
import com.mailpilot.identity.tenancy.application.TenantEntitlements;
import com.mailpilot.identity.tenancy.application.TenantSignInPolicy;
import java.util.List;
import java.util.UUID;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Adds the MailPilot claim contract (plan 9.2) to access tokens and profile claims to ID tokens.
 * Claims are recomputed at every issue, so role changes apply at the next silent renewal. A client
 * only issues tokens to its own user type: tenant users cannot use the platform console client and
 * platform operators cannot use the tenant app client (D-11).
 */
@Component
public class TokenClaimsCustomizer implements OAuth2TokenCustomizer<JwtEncodingContext> {

    private final UserAccountRepository accounts;
    private final AccessResolver access;
    private final TenantSignInPolicy tenants;
    private final TenantEntitlements entitlements;
    private final SessionRegistry sessions;

    public TokenClaimsCustomizer(
            UserAccountRepository accounts,
            AccessResolver access,
            TenantSignInPolicy tenants,
            TenantEntitlements entitlements,
            SessionRegistry sessions) {
        this.sessions = sessions;
        this.entitlements = entitlements;
        this.accounts = accounts;
        this.access = access;
        this.tenants = tenants;
    }

    @Override
    @Transactional(readOnly = true)
    public void customize(JwtEncodingContext context) {
        boolean accessToken = OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType());
        boolean idToken =
                OidcParameterNames.ID_TOKEN.equals(context.getTokenType().getValue());
        if (!accessToken && !idToken) {
            return;
        }
        UserAccount account = account(context.getPrincipal().getName());
        String allowedType =
                context.getRegisteredClient().getClientSettings().getSetting(ClientRegistrar.USER_TYPE_SETTING);
        if (allowedType != null && !allowedType.equals(account.getUserType().name())) {
            throw denied("This account cannot sign in to this application.");
        }
        if (account.getStatus() != UserStatus.ACTIVE) {
            throw denied("This account is not active.");
        }
        if (!tenants.allowsSignIn(account.getTenantId())) {
            // Also ends silent renewal for a company suspended while its people are signed in.
            throw denied("This company's account is suspended or closed.");
        }
        var claims = context.getClaims();
        // The browser session this sign-in belongs to (module 3.3): named in the token, refused once ended.
        if (context.getPrincipal().getDetails() instanceof WebAuthenticationDetails details
                && details.getSessionId() != null) {
            UUID sid = sessions.openSessionFor(account.getId(), details.getSessionId())
                    .orElseThrow(() -> denied("This session was signed out. Sign in again."));
            claims.claim("sid", sid.toString());
        }
        claims.claim("name", account.getName());
        if (idToken) {
            claims.claim("email", account.getEmail());
            claims.claim("locale", account.getLocale());
            claims.claim("zoneinfo", account.getTimeZone());
            return;
        }
        AccessClaims grants = access.resolve(account.getTenantId(), account.getId());
        claims.claim("user_type", account.getUserType().name());
        if (account.getTenantId() != null) {
            claims.claim("tenant_id", account.getTenantId().toString());
            // The company's plan, so the gateway and the app can hide what it does not include.
            entitlements.of(account.getTenantId()).ifPresent(e -> {
                claims.claim("plan", e.planCode());
                claims.claim("features", e.features());
            });
        }
        claims.claim("roles", grants.roles());
        claims.claim("perms", grants.permissions());
        claims.claim("perm_scopes", grants.permissionScopes());
        claims.claim("ws", grants.workspaces().stream().map(UUID::toString).toList());
        // How the person signed in, so sensitive actions can ask for a fresh second step (plan 9.1).
        boolean otp = context.getPrincipal().getAuthorities().stream()
                .anyMatch(a -> MfaService.OTP_AUTHORITY.equals(a.getAuthority()));
        claims.claim("amr", otp ? List.of("pwd", "otp") : List.of("pwd"));
    }

    private UserAccount account(String principalName) {
        UUID id;
        try {
            id = UUID.fromString(principalName);
        } catch (IllegalArgumentException e) {
            throw denied("Unknown account.");
        }
        return accounts.findById(id)
                .filter(a -> !a.isDeleted())
                .filter(a -> a.getUserType() == UserType.TENANT || a.getUserType() == UserType.PLATFORM)
                .orElseThrow(() -> denied("Unknown account."));
    }

    private static OAuth2AuthenticationException denied(String description) {
        return new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.ACCESS_DENIED, description, null));
    }
}
