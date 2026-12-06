package com.mailpilot.gateway;

import com.mailpilot.common.test.TestJwt;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;

@TestConfiguration(proxyBeanMethods = false)
class GatewayTestSupport {

    @Bean
    @Primary
    ReactiveJwtDecoder testReactiveJwtDecoder() {
        NimbusReactiveJwtDecoder decoder =
                NimbusReactiveJwtDecoder.withPublicKey(TestJwt.publicKey()).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(TestJwt.ISSUER));
        return decoder;
    }
}
