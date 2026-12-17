package com.mailpilot.common.test.security;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Makes the service under test trust {@link TestJwt} tokens instead of identity-service's keys.
 * Add {@code @Import(TestJwtConfiguration.class)} to tests of services that use common-security.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestJwtConfiguration {

    @Bean
    JwtDecoder testJwtDecoder() {
        return TestJwt.decoder();
    }
}
