package com.mailpilot.identity.authserver.infrastructure;

import com.mailpilot.identity.account.application.AccountService;
import com.mailpilot.identity.account.application.AccountService.TokenClaims;
import com.mailpilot.identity.account.application.SignInHistory;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.config.annotation.web.configuration.OAuth2AuthorizationServerConfiguration;
import org.springframework.security.oauth2.server.authorization.config.annotation.web.configurers.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcLogoutAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.oidc.web.authentication.OidcLogoutAuthenticationSuccessHandler;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.logout.CompositeLogoutHandler;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * OAuth 2.1 / OIDC authorization server (project_plan.md 9.1). Three security chains in this service:
 * <ol>
 *   <li>{@code @Order(1)} protocol endpoints: /oauth2/authorize, /oauth2/token, /oauth2/jwks,
 *       /.well-known/*, /userinfo, /connect/logout;</li>
 *   <li>{@code @Order(2)} the pages: sign in, invitation, forgot and change password ({@link LoginConfig});</li>
 *   <li>common-security's stateless JWT chain for everything else (/api/**).</li>
 * </ol>
 */
@Configuration(proxyBeanMethods = false)
public class AuthorizationServerConfig {

    @Bean
    @Order(1)
    public SecurityFilterChain authorizationServerChain(
            HttpSecurity http, CorsConfigurationSource identityCors, AccountService accounts, SignInHistory history)
            throws Exception {
        OAuth2AuthorizationServerConfigurer server = OAuth2AuthorizationServerConfigurer.authorizationServer();
        OidcLogoutAuthenticationSuccessHandler afterLogout = new OidcLogoutAuthenticationSuccessHandler();
        afterLogout.setLogoutHandler(
                new CompositeLogoutHandler(recordSignOut(history), new SecurityContextLogoutHandler()));
        http.securityMatcher(server.getEndpointsMatcher())
                .with(
                        server,
                        s -> s.oidc(oidc -> oidc.logoutEndpoint(logout -> logout.logoutResponseHandler(afterLogout))))
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .cors(c -> c.configurationSource(identityCors))
                .addFilterAfter(new PasswordChangeRequiredFilter(accounts), SecurityContextHolderFilter.class)
                .exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(
                        new LoginUrlAuthenticationEntryPoint("/login"),
                        new MediaTypeRequestMatcher(MediaType.TEXT_HTML)))
                .oauth2ResourceServer(rs -> rs.jwt(Customizer.withDefaults())); // for /userinfo
        return http.build();
    }

    /** Sign-outs go into the sign-in history; the history never stands in the way of signing out. */
    static LogoutHandler recordSignOut(SignInHistory history) {
        return (request, response, authentication) -> {
            Authentication user =
                    authentication instanceof OidcLogoutAuthenticationToken logout && logout.isPrincipalAuthenticated()
                            ? (Authentication) logout.getPrincipal()
                            : authentication;
            UUID userId = user == null ? null : userIdOf(user);
            if (userId != null) {
                LoginConfig.quietly(() -> history.signedOut(userId, LoginConfig.origin(request)));
            }
        };
    }

    @Bean
    public AuthorizationServerSettings authorizationServerSettings(IdentityProperties props) {
        return AuthorizationServerSettings.builder().issuer(props.issuer()).build();
    }

    @Bean
    public JWKSource<SecurityContext> jwkSource(IdentityProperties props) {
        RSAKey key = SigningKeys.load(props.signingKey());
        return new ImmutableJWKSet<>(new JWKSet(key));
    }

    /** Validates tokens for /userinfo and this service's own /api/** (common-security uses this bean). */
    @Bean
    public JwtDecoder jwtDecoder(JWKSource<SecurityContext> jwkSource, IdentityProperties props) {
        NimbusJwtDecoder decoder = (NimbusJwtDecoder) OAuth2AuthorizationServerConfiguration.jwtDecoder(jwkSource);
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(props.issuer()));
        return decoder;
    }

    /**
     * Browser apps: public clients, so authorization code + PKCE, no client secret and no refresh
     * token (renewal is a silent authorization request). The id is the client id, kept stable because
     * stored authorizations refer to it.
     */
    @Bean
    public RegisteredClientRepository registeredClients(IdentityProperties props) {
        List<RegisteredClient> clients = props.clients().stream()
                .map(c -> RegisteredClient.withId(c.clientId())
                        .clientId(c.clientId())
                        .clientName(c.name() == null ? c.clientId() : c.name())
                        .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        .redirectUris(uris -> uris.addAll(c.redirectUris()))
                        .postLogoutRedirectUris(uris -> uris.addAll(
                                c.postLogoutRedirectUris() == null ? List.of() : c.postLogoutRedirectUris()))
                        .scope(OidcScopes.OPENID)
                        .scope(OidcScopes.PROFILE)
                        .scope(OidcScopes.EMAIL)
                        .clientSettings(ClientSettings.builder()
                                .requireProofKey(true)
                                .requireAuthorizationConsent(false)
                                .build())
                        .tokenSettings(TokenSettings.builder()
                                .accessTokenTimeToLive(props.accessTokenTtl())
                                .build())
                        .build())
                .toList();
        if (clients.isEmpty()) {
            throw new IllegalStateException("Configure at least one client under mailpilot.identity.clients");
        }
        return new InMemoryRegisteredClientRepository(clients);
    }

    @Bean
    public OAuth2AuthorizationService authorizationService(JdbcTemplate jdbc, RegisteredClientRepository clients) {
        return new JdbcOAuth2AuthorizationService(jdbc, clients);
    }

    @Bean
    public OAuth2AuthorizationConsentService authorizationConsentService(
            JdbcTemplate jdbc, RegisteredClientRepository clients) {
        return new JdbcOAuth2AuthorizationConsentService(jdbc, clients);
    }

    /**
     * Access tokens carry {@code sub}, {@code name}, {@code email}, {@code roles}, {@code perms} and
     * {@code perm_scopes}; ID tokens carry name and email. Rebuilt at every renewal: a deactivated
     * user, or one who must still change the first password, gets no token at all.
     */
    @Bean
    public OAuth2TokenCustomizer<JwtEncodingContext> mailpilotClaims(AccountService accounts) {
        return ctx -> {
            UUID userId = userIdOf(ctx.getPrincipal());
            if (userId == null) {
                return; // not a user (e.g. a future client_credentials token)
            }
            TokenClaims c = accounts.claimsFor(userId);
            if (!c.mayHaveTokens()) {
                throw new OAuth2AuthenticationException(
                        new OAuth2Error(OAuth2ErrorCodes.ACCESS_DENIED, "This account cannot sign in", null));
            }
            if (OAuth2TokenType.ACCESS_TOKEN.equals(ctx.getTokenType())) {
                // ArrayList, not List.copyOf: the stored authorization is read back through Spring
                // Security's Jackson allowlist (sign-out), which rejects JDK immutable lists.
                ctx.getClaims()
                        .claim("name", c.name())
                        .claim("email", c.email())
                        .claim("roles", new ArrayList<>(c.roles()))
                        .claim("perms", new ArrayList<>(c.permissions()));
                if (!c.permissionScopes().isEmpty()) {
                    ctx.getClaims().claim("perm_scopes", new ArrayList<>(c.permissionScopes()));
                }
            } else if (OidcParameterNames.ID_TOKEN.equals(ctx.getTokenType().getValue())) {
                ctx.getClaims().claim("name", c.name()).claim("email", c.email());
            }
        };
    }

    @Bean
    public CorsConfigurationSource identityCors(IdentityProperties props) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(props.allowedOrigins());
        cors.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        cors.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/oauth2/**", cors);
        source.registerCorsConfiguration("/userinfo", cors);
        source.registerCorsConfiguration("/.well-known/**", cors);
        return source;
    }

    static UUID userIdOf(Authentication principal) {
        if (principal == null) {
            return null;
        }
        try {
            return UUID.fromString(principal.getName());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
