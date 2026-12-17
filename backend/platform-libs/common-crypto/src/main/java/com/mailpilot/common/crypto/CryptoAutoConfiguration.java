package com.mailpilot.common.crypto;

import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** Crypto beans for services that configure keys. Another {@link KeyEncryptionKeys} bean (for example a hardware or external key store) replaces the local one. */
@AutoConfiguration
@EnableConfigurationProperties(CryptoProperties.class)
public class CryptoAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty("mailpilot.crypto.active-master-key")
    KeyEncryptionKeys localKeyEncryptionKeys(CryptoProperties properties) {
        return new LocalKeyEncryptionKeys(properties.masterKeys(), properties.activeMasterKey());
    }

    @Bean
    @ConditionalOnMissingBean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnBean(KeyEncryptionKeys.class)
    EnvelopeEncryptor envelopeEncryptor(KeyEncryptionKeys keys) {
        return new EnvelopeEncryptor(keys);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty("mailpilot.crypto.active-signing-key")
    TokenSigner tokenSigner(CryptoProperties properties) {
        Map<Integer, byte[]> keys = new HashMap<>();
        properties
                .signingKeys()
                .forEach((version, secret) ->
                        keys.put(version, Base64.getDecoder().decode(secret.strip())));
        return new TokenSigner(keys, properties.activeSigningKey());
    }
}
