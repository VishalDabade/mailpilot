package com.mailpilot.common.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AuditMaskingTest {

    @Test
    void masksSecretsAndEmailsRecursively() {
        Map<String, Object> masked = AuditMasking.mask(Map.of(
                "smtpPassword", "hunter2",
                "api-key", "k",
                "totp_secret", "s",
                "email", "ana@example.com",
                "name", "Ana",
                "nested", Map.of("accessToken", "t", "recipients", List.of("bo@example.org", "plain"))));

        assertThat(masked)
                .containsEntry("smtpPassword", "***")
                .containsEntry("api-key", "***")
                .containsEntry("totp_secret", "***")
                .containsEntry("email", "a***@example.com")
                .containsEntry("name", "Ana");
        assertThat(masked.get("nested"))
                .isEqualTo(Map.of("accessToken", "***", "recipients", List.of("b***@example.org", "plain")));
        assertThat(AuditMasking.mask(null)).isEmpty();
    }
}
