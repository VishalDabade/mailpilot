package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.identity.mfa.application.Totp;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** RFC 6238 test vectors (SHA-1 seed "12345678901234567890"), shortened to 6 digits. */
class TotpTest {

    // Public RFC 6238 test vector (base32 of the RFC seed), not a secret.
    private static final String SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"; // gitleaks:allow

    @Test
    void matchesTheRfcVectors() {
        assertThat(Totp.code(SECRET, Totp.step(Instant.ofEpochSecond(59)))).isEqualTo("287082");
        assertThat(Totp.code(SECRET, Totp.step(Instant.ofEpochSecond(1111111109))))
                .isEqualTo("081804");
        assertThat(Totp.code(SECRET, Totp.step(Instant.ofEpochSecond(1234567890))))
                .isEqualTo("005924");
        assertThat(Totp.code(SECRET, Totp.step(Instant.ofEpochSecond(2000000000))))
                .isEqualTo("279037");
    }

    @Test
    void acceptsOneStepOfClockDriftAndEachStepOnce() {
        Instant now = Instant.ofEpochSecond(1234567890);
        long step = Totp.step(now);
        assertThat(Totp.matchingStep(SECRET, Totp.code(SECRET, step - 1), now, null))
                .hasValue(step - 1);
        assertThat(Totp.matchingStep(SECRET, Totp.code(SECRET, step + 1), now, null))
                .hasValue(step + 1);
        assertThat(Totp.matchingStep(SECRET, Totp.code(SECRET, step - 2), now, null))
                .isEmpty();
        assertThat(Totp.matchingStep(SECRET, Totp.code(SECRET, step), now, step))
                .as("already used")
                .isEmpty();
        assertThat(Totp.matchingStep(SECRET, "005 924", now, null))
                .as("spaces allowed")
                .hasValue(step);
        assertThat(Totp.matchingStep(SECRET, "12345", now, null)).isEmpty();
        assertThat(Totp.matchingStep(SECRET, null, now, null)).isEmpty();
    }

    @Test
    void newSecretsAreLongAndUnique() {
        String a = Totp.newSecret();
        assertThat(a).hasSize(32).matches("[A-Z2-7]+");
        assertThat(Totp.newSecret()).isNotEqualTo(a);
        assertThat(Totp.otpauthUri("MailPilot", "a b@acme.test", a))
                .startsWith("otpauth://totp/MailPilot:a%20b%40acme.test?secret=" + a + "&issuer=MailPilot");
    }
}
