package com.mailpilot.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mailpilot.common.web.autoconfigure.DevelopmentDefaultsGuard;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class DevelopmentDefaultsGuardTest {

    private final DevelopmentDefaultsGuard guard = new DevelopmentDefaultsGuard();

    private static StandardEnvironment environment(Map<String, Object> values) {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("application.yml", values));
        return env;
    }

    @Test
    void localDevelopmentKeepsTheBuiltInValues() {
        StandardEnvironment env = environment(Map.of(
                "mailpilot.events.secret", "local-dev-audience-events-secret",
                "mailpilot.identity.mail.log-links", "true"));

        assertThatCode(() -> guard.postProcessEnvironment(env, new SpringApplication()))
                .doesNotThrowAnyException();
    }

    @Test
    void anotherEnvironmentRefusesDevelopmentSecretsAndNamesOnlyTheSettings() {
        StandardEnvironment env = environment(Map.of(
                "mailpilot.environment", "production",
                "mailpilot.events.secret", "local-dev-audience-events-secret",
                "mailpilot.crypto.master-keys.k1", "yRuBsVAA3arzT+IcnvLzCpK2M8VdIoV5VtqCCR5KI5M=",
                "mailpilot.identity.mail.log-links", "true",
                "mailpilot.identity.bootstrap.enabled", "true",
                "mailpilot.identity.bootstrap.admin.password", "Change-me-now-2026"));

        assertThatThrownBy(() -> guard.postProcessEnvironment(env, new SpringApplication()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("production")
                .hasMessageContaining("mailpilot.events.secret")
                .hasMessageContaining("mailpilot.crypto.master-keys.k1")
                .hasMessageContaining("mailpilot.identity.mail.log-links")
                .hasMessageContaining("mailpilot.identity.bootstrap.admin.password")
                .hasMessageNotContaining("local-dev-audience-events-secret")
                .hasMessageNotContaining("Change-me-now-2026");
    }

    @Test
    void anotherEnvironmentStartsWithItsOwnValues() {
        StandardEnvironment env = environment(Map.of(
                "mailpilot.environment", "production",
                "mailpilot.events.secret", "f3K9q2-long-random-value-from-the-vault",
                "mailpilot.identity.mail.log-links", "false",
                "mailpilot.identity.bootstrap.enabled", "false",
                "mailpilot.identity.bootstrap.admin.password", "Change-me-now-2026"));

        assertThatCode(() -> guard.postProcessEnvironment(env, new SpringApplication()))
                .doesNotThrowAnyException();
    }

    @Test
    void unresolvablePlaceholdersAreLeftToTheirOwnCheck() {
        StandardEnvironment env = environment(
                Map.of("mailpilot.environment", "test", "mailpilot.storage.s3.secret-key", "${S3_SECRET_KEY}"));

        assertThatCode(() -> guard.postProcessEnvironment(env, new SpringApplication()))
                .doesNotThrowAnyException();
        assertThat(env.getProperty("mailpilot.environment")).isEqualTo("test");
    }
}
