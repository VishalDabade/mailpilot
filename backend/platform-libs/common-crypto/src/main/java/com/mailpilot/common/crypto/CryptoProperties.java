package com.mailpilot.common.crypto;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code mailpilot.crypto.*}. Keys come from the secret store (environment), never from git.
 *
 * @param masterKeys        id → base64 of a 32-byte key; enables {@link EnvelopeEncryptor}
 * @param activeMasterKey   id used for new values
 * @param signingKeys       version (0–255) → base64 of a 32+ byte secret; enables {@link TokenSigner}
 * @param activeSigningKey  version used for new tokens
 */
@ConfigurationProperties("mailpilot.crypto")
public record CryptoProperties(
        Map<String, String> masterKeys,
        String activeMasterKey,
        Map<Integer, String> signingKeys,
        Integer activeSigningKey) {}
