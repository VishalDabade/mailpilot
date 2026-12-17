package com.mailpilot.common.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class CryptoTest {

    private static String key() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        return Base64.getEncoder().encodeToString(b);
    }

    private final String k1 = key();
    private final String k2 = key();

    @Test
    void envelopeRoundTripIsBoundToContextAndDetectsTampering() {
        EnvelopeEncryptor enc = new EnvelopeEncryptor(new LocalKeyEncryptionKeys(Map.of("k1", k1), "k1"));
        String stored = enc.encrypt("smtp-password-ü", "smtp_password:provider-1");

        assertThat(stored).startsWith("v1.k1.").doesNotContain("smtp-password");
        assertThat(enc.decryptToString(stored, "smtp_password:provider-1")).isEqualTo("smtp-password-ü");
        assertThat(enc.encrypt("same", "c")).isNotEqualTo(enc.encrypt("same", "c"));

        assertThatThrownBy(() -> enc.decrypt(stored, "smtp_password:provider-2"))
                .isInstanceOf(CryptoException.class);
        String[] p = stored.split("\\.");
        char last = p[3].charAt(5);
        String tampered = p[0] + "." + p[1] + "." + p[2] + "." + p[3].substring(0, 5) + (last == 'A' ? 'B' : 'A')
                + p[3].substring(6);
        assertThatThrownBy(() -> enc.decrypt(tampered, "smtp_password:provider-1"))
                .isInstanceOf(CryptoException.class);
        assertThatThrownBy(() -> enc.decrypt("plain", "c")).isInstanceOf(CryptoException.class);
        assertThatThrownBy(() -> enc.encrypt("x", " ")).isInstanceOf(CryptoException.class);
    }

    @Test
    void masterKeyRotationKeepsOldValuesReadableAndRewraps() {
        EnvelopeEncryptor before = new EnvelopeEncryptor(new LocalKeyEncryptionKeys(Map.of("k1", k1), "k1"));
        String old = before.encrypt("secret", "ctx");
        EnvelopeEncryptor after = new EnvelopeEncryptor(new LocalKeyEncryptionKeys(Map.of("k1", k1, "k2", k2), "k2"));

        assertThat(after.needsRewrap(old)).isTrue();
        assertThat(after.decryptToString(old, "ctx")).isEqualTo("secret");
        String rewrapped = after.rewrap(old, "ctx");
        assertThat(rewrapped).startsWith("v1.k2.");
        assertThat(after.needsRewrap(rewrapped)).isFalse();
        assertThat(after.decryptToString(rewrapped, "ctx")).isEqualTo("secret");
    }

    @Test
    void rejectsBadKeys() {
        assertThatThrownBy(() -> new LocalKeyEncryptionKeys(Map.of("k1", "c2hvcnQ="), "k1"))
                .isInstanceOf(CryptoException.class);
        assertThatThrownBy(() -> new LocalKeyEncryptionKeys(Map.of("k1", k1), "k9"))
                .isInstanceOf(CryptoException.class);
        assertThatThrownBy(() -> new LocalKeyEncryptionKeys(Map.of("bad id", k1), "bad id"))
                .isInstanceOf(CryptoException.class);
    }

    @Test
    void signedTokensVerifyRotateAndRejectTampering() {
        byte[] s1 = Base64.getDecoder().decode(k1);
        byte[] s2 = Base64.getDecoder().decode(k2);
        byte[] payload = "campaign:42|contact:7".getBytes(StandardCharsets.UTF_8);
        TokenSigner v1 = new TokenSigner(Map.of(1, s1), 1);
        String token = v1.sign(payload);

        assertThat(v1.verify(token)).contains(payload);
        TokenSigner rotated = new TokenSigner(Map.of(1, s1, 2, s2), 2);
        assertThat(rotated.verify(token)).as("old links keep working").contains(payload);
        assertThat(rotated.sign(payload)).isNotEqualTo(token);

        byte[] raw = Base64.getUrlDecoder().decode(token);
        raw[3] ^= 1;
        assertThat(v1.verify(Base64.getUrlEncoder().withoutPadding().encodeToString(raw)))
                .isEmpty();
        assertThat(new TokenSigner(Map.of(2, s2), 2).verify(token))
                .as("retired key")
                .isEmpty();
        assertThat(v1.verify("%%%")).isEmpty();
        assertThat(v1.verify("")).isEmpty();
        assertThat(v1.verify(null)).isEmpty();
    }

    @Test
    void hashingHelpers() {
        assertThat(Hashing.emailHash(" Ana@Example.COM "))
                .isEqualTo(Hashing.sha256Hex("ana@example.com"))
                .hasSize(64);
        String token = Hashing.randomToken(32);
        assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(Hashing.tokenHash(token)).isNotEqualTo(token).hasSize(64);
        assertThatThrownBy(() -> Hashing.randomToken(8)).isInstanceOf(IllegalArgumentException.class);
        assertThat(Hashing.maskEmail("ana@example.com")).isEqualTo("a***@example.com");
        assertThat(Hashing.maskEmail("nope")).isEqualTo("***");
    }

    @Test
    void autoConfigurationCreatesBeansOnlyWhenKeysAreConfigured() {
        ApplicationContextRunner runner =
                new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(CryptoAutoConfiguration.class));
        runner.run(
                ctx -> assertThat(ctx).doesNotHaveBean(EnvelopeEncryptor.class).doesNotHaveBean(TokenSigner.class));
        runner.withPropertyValues(
                        "mailpilot.crypto.master-keys.k1=" + k1, "mailpilot.crypto.active-master-key=k1",
                        "mailpilot.crypto.signing-keys.1=" + k2, "mailpilot.crypto.active-signing-key=1")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(EnvelopeEncryptor.class).hasSingleBean(TokenSigner.class);
                    EnvelopeEncryptor enc = ctx.getBean(EnvelopeEncryptor.class);
                    assertThat(enc.decryptToString(enc.encrypt("x", "c"), "c")).isEqualTo("x");
                });
    }
}
