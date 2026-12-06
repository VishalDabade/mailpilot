package com.mailpilot.identity.config;

import com.mailpilot.common.security.UserType;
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
 * Keeps the first-party browser clients registered (D-11): {@code mailpilot-web} for tenant users and
 * {@code mailpilot-admin} for the platform console. Both are public clients with PKCE, no consent
 * screen and no refresh token (silent renewal instead, plan 9.1).
 */
@Component
public class ClientRegistrar {

    public static final String WEB_CLIENT = "mailpilot-web";
    public static final String ADMIN_CLIENT = "mailpilot-admin";

    /** Client setting naming the only user type the client may sign in. */
    public static final String USER_TYPE_SETTING = "mailpilot.user-type";

    private final RegisteredClientRepository clients;
    private final IdentityProperties properties;

    public ClientRegistrar(RegisteredClientRepository clients, IdentityProperties properties) {
        this.clients = clients;
        this.properties = properties;
    }

    public void registerFirstPartyClients() {
        String web = properties.webOrigin();
        save(WEB_CLIENT, "MailPilot", UserType.TENANT, web, web + "/auth/callback", web + "/auth/silent-renew");
        save(
                ADMIN_CLIENT,
                "MailPilot platform console",
                UserType.PLATFORM,
                web,
                web + "/platform/auth/callback",
                web + "/platform/auth/silent-renew");
    }

    private void save(
            String clientId, String name, UserType userType, String origin, String callback, String silentRenew) {
        RegisteredClient existing = clients.findByClientId(clientId);
        RegisteredClient client = RegisteredClient.withId(
                        existing == null ? UUID.randomUUID().toString() : existing.getId())
                .clientId(clientId)
                .clientName(name)
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(callback)
                .redirectUri(silentRenew)
                // The app shows "You have signed out." on its sign-in card for ?signedOut.
                .postLogoutRedirectUri(origin + (userType == UserType.PLATFORM ? "/platform?signedOut" : "/?signedOut"))
                .scope(OidcScopes.OPENID)
                .scope(OidcScopes.PROFILE)
                .clientSettings(ClientSettings.builder()
                        .requireProofKey(true)
                        .requireAuthorizationConsent(false)
                        .setting(USER_TYPE_SETTING, userType.name())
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
