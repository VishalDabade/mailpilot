package com.mailpilot.gateway;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.web.server.SecurityWebFilterChain;

/**
 * Validates the JWT (signature, issuer, expiry) for {@code /api/**} except public paths. The
 * decoder comes from Spring Boot properties (JWKS of identity-service, or a local public key).
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    /** Added by Spring Boot to the auto-configured {@code ReactiveJwtDecoder}. */
    @Bean
    @ConditionalOnProperty("mailpilot.gateway.jwt-issuer")
    OAuth2TokenValidator<Jwt> gatewayIssuerValidator(GatewayProperties props) {
        return new JwtIssuerValidator(props.jwtIssuer());
    }

    @Bean
    SecurityWebFilterChain gatewaySecurity(ServerHttpSecurity http, GatewayProperties props, GatewayErrors errors) {
        List<String> open = new ArrayList<>(List.of("/actuator/health", "/actuator/health/**"));
        open.addAll(props.publicPaths());

        return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .authorizeExchange(a -> a.pathMatchers(open.toArray(String[]::new))
                        .permitAll()
                        .pathMatchers("/api/**")
                        .authenticated()
                        .anyExchange()
                        .denyAll())
                .oauth2ResourceServer(o -> o.jwt(jwt -> {})
                        .authenticationEntryPoint((exchange, ex) -> {
                            exchange.getResponse().getHeaders().set("WWW-Authenticate", "Bearer");
                            return errors.write(exchange, HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Sign in again.");
                        })
                        .accessDeniedHandler((exchange, ex) ->
                                errors.write(exchange, HttpStatus.FORBIDDEN, "PERMISSION_DENIED", "Access denied.")))
                .exceptionHandling(e -> e.authenticationEntryPoint((exchange, ex) ->
                                errors.write(exchange, HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Sign in again."))
                        .accessDeniedHandler((exchange, ex) ->
                                errors.write(exchange, HttpStatus.FORBIDDEN, "PERMISSION_DENIED", "Access denied.")))
                .build();
    }
}
