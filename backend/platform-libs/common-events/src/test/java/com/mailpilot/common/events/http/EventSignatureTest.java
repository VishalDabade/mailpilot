package com.mailpilot.common.events.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class EventSignatureTest {

    static final String SECRET = "0123456789abcdef-secret";
    static final Duration SKEW = Duration.ofMinutes(5);
    final Instant now = Instant.parse("2026-11-28T10:00:00Z");
    final long ts = now.getEpochSecond();

    @Test
    void validSignatureVerifies() {
        String sig = EventSignature.sign(SECRET, ts, "{\"a\":1}");

        assertThat(sig).startsWith("sha256=");
        assertThat(EventSignature.verify(SECRET, Long.toString(ts), sig, "{\"a\":1}", now, SKEW))
                .isTrue();
    }

    @Test
    void tamperedBodyWrongSecretOrTimestampFail() {
        String sig = EventSignature.sign(SECRET, ts, "{\"a\":1}");

        assertThat(EventSignature.verify(SECRET, Long.toString(ts), sig, "{\"a\":2}", now, SKEW))
                .isFalse();
        assertThat(EventSignature.verify("another-secret-0000", Long.toString(ts), sig, "{\"a\":1}", now, SKEW))
                .isFalse();
        assertThat(EventSignature.verify(SECRET, Long.toString(ts + 1), sig, "{\"a\":1}", now, SKEW))
                .as("timestamp is part of the signature")
                .isFalse();
    }

    @Test
    void staleOrFutureRequestsAreRejected() {
        long old = ts - 301;
        assertThat(EventSignature.verify(
                        SECRET, Long.toString(old), EventSignature.sign(SECRET, old, "x"), "x", now, SKEW))
                .isFalse();
        long future = ts + 301;
        assertThat(EventSignature.verify(
                        SECRET, Long.toString(future), EventSignature.sign(SECRET, future, "x"), "x", now, SKEW))
                .isFalse();
    }

    @Test
    void missingOrGarbageHeadersFail() {
        assertThat(EventSignature.verify(null, "1", "sha256=x", "x", now, SKEW)).isFalse();
        assertThat(EventSignature.verify(SECRET, null, "sha256=x", "x", now, SKEW))
                .isFalse();
        assertThat(EventSignature.verify(SECRET, "yesterday", "sha256=x", "x", now, SKEW))
                .isFalse();
        assertThat(EventSignature.verify(SECRET, Long.toString(ts), null, "x", now, SKEW))
                .isFalse();
    }

    @Test
    void shortSecretsAreRefused() {
        assertThatThrownBy(() -> EventSignature.sign("short", ts, "x")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void typePatterns() {
        assertThat(HttpEventForwarder.matches(List.of("campaign.send.*"), "campaign.send.started.v1"))
                .isTrue();
        assertThat(HttpEventForwarder.matches(List.of("campaign.send.*"), "campaign.campaign.created.v1"))
                .isFalse();
        assertThat(HttpEventForwarder.matches(List.of("a.b.c.v1"), "a.b.c.v1")).isTrue();
        assertThat(HttpEventForwarder.matches(List.of("a.b.c.v1"), "a.b.c.v2")).isFalse();
    }
}
