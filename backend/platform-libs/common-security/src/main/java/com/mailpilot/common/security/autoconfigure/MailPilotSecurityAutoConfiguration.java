package com.mailpilot.common.security.autoconfigure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.security.MailPilotJwtConverter;
import com.mailpilot.common.security.web.AccessDeniedRecorder;
import com.mailpilot.common.security.web.IdentityConsistencyFilter;
import com.mailpilot.common.security.web.LoggingAccessDeniedRecorder;
import com.mailpilot.common.security.web.PermissionInterceptor;
import com.mailpilot.common.security.web.SecurityErrorWriter;
import com.mailpilot.common.security.web.SecurityExceptionAdvice;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Every endpoint needs a valid bearer token except health/info/prometheus, API docs (configurable)
 * and {@code mailpilot.security.public-paths}. Stateless: no sessions, no cookies, so no CSRF.
 */
@AutoConfiguration(before = SecurityAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableWebSecurity
@EnableConfigurationProperties(MailPilotSecurityProperties.class)
public class MailPilotSecurityAutoConfiguration {

    public static final int API_CHAIN_ORDER = Ordered.LOWEST_PRECEDENCE - 100;

    @Bean
    @ConditionalOnMissingBean
    public AccessDeniedRecorder accessDeniedRecorder() {
        return new LoggingAccessDeniedRecorder();
    }

    @Bean
    public SecurityErrorWriter securityErrorWriter(ObjectMapper mapper, AccessDeniedRecorder recorder) {
        return new SecurityErrorWriter(mapper, recorder);
    }

    @Bean
    @ConditionalOnMissingBean
    public MailPilotJwtConverter mailpilotJwtConverter() {
        return new MailPilotJwtConverter();
    }

    /**
     * The API chain. Lowest priority and matching everything, so a service can put more specific
     * chains in front of it (identity-service's login and OAuth2 endpoints) without replacing it.
     */
    @Bean
    @Order(API_CHAIN_ORDER)
    @ConditionalOnMissingBean(name = "mailpilotSecurityFilterChain")
    public SecurityFilterChain mailpilotSecurityFilterChain(
            HttpSecurity http,
            MailPilotSecurityProperties props,
            SecurityErrorWriter errors,
            MailPilotJwtConverter converter)
            throws Exception {
        http.csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .logout(l -> l.disable())
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(
                                    "/actuator/health", "/actuator/health/**", "/actuator/info", "/actuator/prometheus")
                            .permitAll();
                    if (props.permitApiDocs()) {
                        auth.requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**")
                                .permitAll();
                    }
                    props.publicPaths().forEach(p -> auth.requestMatchers(p).permitAll());
                    auth.anyRequest().authenticated();
                })
                .oauth2ResourceServer(rs -> rs.jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint(errors.entryPoint())
                        .accessDeniedHandler(errors.accessDeniedHandler()))
                .exceptionHandling(e -> e.authenticationEntryPoint(errors.entryPoint())
                        .accessDeniedHandler(errors.accessDeniedHandler()))
                .addFilterAfter(new IdentityConsistencyFilter(errors), BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    /** From mailpilot.security.jwt: JWKS URI (identity-service) or a PEM public key (local dev). */
    @Bean
    @ConditionalOnMissingBean
    public JwtDecoder mailpilotJwtDecoder(MailPilotSecurityProperties props) {
        MailPilotSecurityProperties.Jwt jwt = props.jwt();
        NimbusJwtDecoder decoder;
        if (jwt.jwksUri() != null && !jwt.jwksUri().isBlank()) {
            decoder = NimbusJwtDecoder.withJwkSetUri(jwt.jwksUri()).build();
        } else if (jwt.publicKeyLocation() != null) {
            decoder = NimbusJwtDecoder.withPublicKey(PemKeys.readRsaPublicKey(jwt.publicKeyLocation()))
                    .build();
        } else {
            throw new IllegalStateException(
                    "Set mailpilot.security.jwt.jwks-uri (identity-service) or mailpilot.security.jwt.public-key-location");
        }
        OAuth2TokenValidator<Jwt> validator =
                jwt.issuer() == null || jwt.issuer().isBlank()
                        ? JwtValidators.createDefault()
                        : JwtValidators.createDefaultWithIssuer(jwt.issuer());
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validator));
        return decoder;
    }

    @Bean
    public WebMvcConfigurer mailpilotPermissionInterceptorConfigurer(AccessDeniedRecorder recorder) {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new PermissionInterceptor(recorder));
            }
        };
    }

    @Bean
    public SecurityExceptionAdvice mailpilotSecurityExceptionAdvice() {
        return new SecurityExceptionAdvice();
    }
}
