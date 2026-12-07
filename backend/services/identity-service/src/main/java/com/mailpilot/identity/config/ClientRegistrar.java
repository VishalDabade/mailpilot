package com.mailpilot.identity.config;

import java.time.Duration;
import java.util.UUID;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.OAuth2TokenFormat;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.stereotype.Component;

/**
 * Keeps the web app registered as a public client: authorization code with PKCE, no consent screen and no
 * refresh token (the app renews silently through the sign-in session).
 */
@Component
public class ClientRegistrar {

    public static final String WEB_CLIENT = "mailpilot-web";

    private final RegisteredClientRepository clients;
    private final IdentityProperties properties;

    public ClientRegistrar(RegisteredClientRepository clients, IdentityProperties properties) {
        this.clients = clients;
        this.properties = properties;
    }

    public void registerWebClient() {
        String web = properties.webOrigin();
        RegisteredClient existing = clients.findByClientId(WEB_CLIENT);
        RegisteredClient client = RegisteredClient.withId(
                        existing == null ? UUID.randomUUID().toString() : existing.getId())
                .clientId(WEB_CLIENT)
                .clientName("MailPilot")
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(web + "/auth/callback")
                .redirectUri(web + "/auth/silent-renew")
                // The app shows "You have signed out." for ?signedOut.
                .postLogoutRedirectUri(web + "/?signedOut")
                .scope(OidcScopes.OPENID)
                .scope(OidcScopes.PROFILE)
                .clientSettings(ClientSettings.builder()
                        .requireProofKey(true)
                        .requireAuthorizationConsent(false)
                        .build())
                .tokenSettings(TokenSettings.builder()
                        .accessTokenFormat(OAuth2TokenFormat.SELF_CONTAINED)
                        .accessTokenTimeToLive(properties.accessTokenTtl())
                        .authorizationCodeTimeToLive(Duration.ofMinutes(2))
                        .idTokenSignatureAlgorithm(SignatureAlgorithm.RS256)
                        .build())
                .build();
        clients.save(client);
    }
}
