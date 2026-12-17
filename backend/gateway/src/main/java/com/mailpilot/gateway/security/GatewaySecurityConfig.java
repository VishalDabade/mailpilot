package com.mailpilot.gateway.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.gateway.config.GatewayProperties;
import com.mailpilot.gateway.error.GatewayErrors;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.web.cors.reactive.CorsConfigurationSource;

/**
 * Edge authentication: every /api/** request needs a valid bearer token, except
 * {@code mailpilot.gateway.public-paths}. Stateless (no session, no cookies, so no CSRF).
 */
@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
public class GatewaySecurityConfig {

    @Bean
    public SecurityWebFilterChain gatewaySecurity(
            ServerHttpSecurity http, GatewayProperties props, CorsConfigurationSource cors, ObjectMapper mapper) {
        ServerAuthenticationEntryPoint entryPoint = (exchange, ex) -> {
            exchange.getResponse().getHeaders().set("WWW-Authenticate", "Bearer");
            boolean badToken = ex instanceof OAuth2AuthenticationException
                    || ex.getCause() instanceof OAuth2AuthenticationException;
            return badToken
                    ? GatewayErrors.write(
                            exchange,
                            mapper,
                            HttpStatus.UNAUTHORIZED,
                            "INVALID_TOKEN",
                            "The access token is invalid or expired")
                    : GatewayErrors.write(
                            exchange, mapper, HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication required");
        };
        ServerAccessDeniedHandler denied = (exchange, ex) ->
                GatewayErrors.write(exchange, mapper, HttpStatus.FORBIDDEN, "PERMISSION_DENIED", "Access denied");

        http.csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .cors(c -> c.configurationSource(cors))
                .authorizeExchange(auth -> {
                    auth.pathMatchers(HttpMethod.OPTIONS).permitAll();
                    auth.pathMatchers(
                                    "/actuator/health", "/actuator/health/**", "/actuator/info", "/actuator/prometheus")
                            .permitAll();
                    props.publicPaths().forEach(p -> auth.pathMatchers(p).permitAll());
                    auth.pathMatchers("/api/**").authenticated();
                    auth.anyExchange().permitAll(); // non-API paths: no route → 404 from the gateway
                })
                .oauth2ResourceServer(rs ->
                        rs.jwt(jwt -> {}).authenticationEntryPoint(entryPoint).accessDeniedHandler(denied))
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint).accessDeniedHandler(denied))
                .addFilterAfter(new TokenIdentityFilter(), SecurityWebFiltersOrder.AUTHENTICATION);
        return http.build();
    }

    /** JWKS URI (identity-service) wins; otherwise the local development PEM key. */
    @Bean
    @ConditionalOnMissingBean
    public ReactiveJwtDecoder gatewayJwtDecoder(GatewayProperties props) {
        GatewayProperties.Jwt jwt = props.jwt();
        NimbusReactiveJwtDecoder decoder;
        if (jwt.jwksUri() != null && !jwt.jwksUri().isBlank()) {
            decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwt.jwksUri()).build();
        } else if (jwt.publicKeyLocation() != null) {
            decoder = NimbusReactiveJwtDecoder.withPublicKey(readPem(jwt.publicKeyLocation()))
                    .build();
        } else {
            throw new IllegalStateException(
                    "Set mailpilot.gateway.jwt.jwks-uri (identity-service) or mailpilot.gateway.jwt.public-key-location");
        }
        decoder.setJwtValidator(
                jwt.issuer() == null || jwt.issuer().isBlank()
                        ? JwtValidators.createDefault()
                        : JwtValidators.createDefaultWithIssuer(jwt.issuer()));
        return decoder;
    }

    static RSAPublicKey readPem(Resource resource) {
        if (!resource.exists()) {
            throw new IllegalStateException("JWT public key not found at " + resource
                    + ". Locally, create it with: java tools/dev-token/DevToken.java --init");
        }
        try (InputStream in = resource.getInputStream()) {
            String base64 = new String(in.readAllBytes(), StandardCharsets.US_ASCII)
                    .replace("-----BEGIN PUBLIC KEY-----", "")
                    .replace("-----END PUBLIC KEY-----", "")
                    .replaceAll("\\s", "");
            return (RSAPublicKey) KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (IOException | GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Cannot read JWT public key " + resource, e);
        }
    }
}
