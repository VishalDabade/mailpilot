package com.mailpilot.identity.config;

import com.mailpilot.identity.account.application.CaptchaVerifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class CaptchaConfig {

    private static final Logger log = LoggerFactory.getLogger(CaptchaConfig.class);

    /** No provider chosen yet: accept everything. Sign-up is still limited per address (SignupThrottle). */
    @Bean
    @ConditionalOnMissingBean
    CaptchaVerifier noCaptcha() {
        log.warn("CAPTCHA is not configured: sign-up relies on the per-address limit only");
        return new CaptchaVerifier() {
            @Override
            public boolean verify(String response, String remoteAddress) {
                return true;
            }

            @Override
            public boolean enabled() {
                return false;
            }
        };
    }
}
