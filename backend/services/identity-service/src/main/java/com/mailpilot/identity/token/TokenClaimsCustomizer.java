package com.mailpilot.identity.token;

import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import java.util.UUID;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.stereotype.Component;

/**
 * Adds who signed in to the tokens: {@code user_type}, {@code tenant_id} (company accounts only),
 * {@code name} and {@code email}. {@code sub} is the account id.
 */
@Component
public class TokenClaimsCustomizer implements OAuth2TokenCustomizer<JwtEncodingContext> {

    private final UserAccountRepository accounts;

    public TokenClaimsCustomizer(UserAccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    public void customize(JwtEncodingContext context) {
        boolean accessToken = OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType());
        boolean idToken =
                OidcParameterNames.ID_TOKEN.equals(context.getTokenType().getValue());
        if (!accessToken && !idToken) {
            return;
        }
        UserAccount account = accounts.findById(
                        UUID.fromString(context.getPrincipal().getName()))
                .orElseThrow(() -> new IllegalStateException("Signed-in account no longer exists"));
        context.getClaims().claims(claims -> {
            claims.put("user_type", account.getUserType().name());
            if (account.getTenantId() != null) {
                claims.put("tenant_id", account.getTenantId().toString());
            }
            claims.put("name", account.getName());
            claims.put("email", account.getEmail());
        });
    }
}
