package com.mailpilot.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.security.oauth2.resource.servlet.OAuth2ResourceServerAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Same security setup in every service (reference {@code HrmsSecurityAutoConfiguration}):
 * stateless, bearer JWT only, CSRF off, identity consistency, {@code @RequiresPermission}.
 * The {@code JwtDecoder} comes from Spring Boot properties ({@code issuer-uri}, {@code jwk-set-uri}
 * or {@code public-key-location}).
 */
@AutoConfiguration(before = {SecurityAutoConfiguration.class, OAuth2ResourceServerAutoConfiguration.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableWebSecurity
@EnableConfigurationProperties(MailPilotSecurityProperties.class)
public class MailPilotSecurityAutoConfiguration {

    private static final List<String> ALWAYS_PUBLIC = List.of("/actuator/health", "/actuator/health/**", "/error");

    @Bean
    SecurityErrorWriter mailpilotSecurityErrorWriter(ObjectMapper objectMapper) {
        return new SecurityErrorWriter(objectMapper);
    }

    @Bean
    SecurityFilterChain mailpilotSecurityFilterChain(
            HttpSecurity http, MailPilotSecurityProperties properties, SecurityErrorWriter errors) throws Exception {
        List<String> publicPaths = new ArrayList<>(ALWAYS_PUBLIC);
        publicPaths.addAll(properties.publicPaths());

        http.csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.requestMatchers(publicPaths.toArray(String[]::new))
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(new MailPilotJwtConverter()))
                        .authenticationEntryPoint(errors::unauthorized)
                        .accessDeniedHandler(errors::forbidden))
                .exceptionHandling(
                        e -> e.authenticationEntryPoint(errors::unauthorized).accessDeniedHandler(errors::forbidden))
                .addFilterAfter(new IdentityConsistencyFilter(errors), BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    /** Spring Boot adds {@code OAuth2TokenValidator} beans to its auto-configured {@code JwtDecoder}. */
    @Bean
    @ConditionalOnProperty("mailpilot.security.jwt-issuer")
    OAuth2TokenValidator<Jwt> mailpilotIssuerValidator(MailPilotSecurityProperties properties) {
        return new JwtIssuerValidator(properties.jwtIssuer());
    }

    @Bean
    WebMvcConfigurer mailpilotPermissionInterceptorConfigurer() {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new PermissionInterceptor());
            }
        };
    }
}
