package com.mailpilot.common.events.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.mailpilot.common.events.EventEnvelope;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class HttpEventTransportTest {

    static final String SECRET = "local-test-secret-0123456789abcdef";
    static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");
    final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());

    private EventEnvelope event(String type) {
        return new EventEnvelope(
                UUID.randomUUID(),
                type,
                1,
                NOW,
                "Tenant",
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                null,
                "t1",
                json.createObjectNode().put("a", 1));
    }

    @Test
    void signaturesVerifyOnlyForTheSameSecretBodyAndRecentTime() {
        String sig = EventSignature.sign(SECRET, NOW.getEpochSecond(), "{}");
        String ts = Long.toString(NOW.getEpochSecond());
        assertThat(EventSignature.verify(SECRET, ts, sig, "{}", NOW, Duration.ofMinutes(5)))
                .isTrue();
        assertThat(EventSignature.verify(SECRET, ts, sig, "{ }", NOW, Duration.ofMinutes(5)))
                .isFalse();
        assertThat(EventSignature.verify(SECRET + "x", ts, sig, "{}", NOW, Duration.ofMinutes(5)))
                .isFalse();
        assertThat(EventSignature.verify(SECRET, ts, sig, "{}", NOW.plusSeconds(600), Duration.ofMinutes(5)))
                .isFalse();
        assertThat(EventSignature.verify(null, ts, sig, "{}", NOW, Duration.ofMinutes(5)))
                .isFalse();
        assertThat(EventSignature.verify(SECRET, "nope", sig, "{}", NOW, Duration.ofMinutes(5)))
                .isFalse();
        assertThatThrownBy(() -> EventSignature.sign("short", 0, "")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void pushesSignedEventsOnlyToSubscribersOfTheType() throws Exception {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        var platform = new HttpEventsProperties.Subscription(
                "platform", "http://platform/internal/events", List.of("TenantSignupRequested"), SECRET);
        var notification = new HttpEventsProperties.Subscription(
                "notification", "http://notification/internal/events", List.of("EmailVerificationRequested"), SECRET);
        HttpEventTransport transport = new HttpEventTransport(
                "identity-service",
                List.of(platform, notification),
                builder.build(),
                json,
                Clock.fixed(NOW, ZoneOffset.UTC));

        server.expect(requestTo("http://platform/internal/events"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(EventSignature.SOURCE_HEADER, "identity-service"))
                .andExpect(header(EventSignature.TIMESTAMP_HEADER, Long.toString(NOW.getEpochSecond())))
                .andRespond(withStatus(HttpStatus.ACCEPTED));
        transport.send(event("TenantSignupRequested"));
        transport.send(event("SomethingNobodyWants"));
        server.verify();

        server.reset();
        server.expect(requestTo("http://notification/internal/events")).andRespond(withServerError());
        assertThatThrownBy(() -> transport.send(event("EmailVerificationRequested")))
                .as("a failed push leaves the event in the outbox for a retry")
                .isInstanceOf(Exception.class);
    }

    @Test
    void misconfiguredSubscriptionsFailAtStart() {
        var noSecret = new HttpEventsProperties.Subscription("x", "http://x", List.of("A"), null);
        assertThatThrownBy(() ->
                        new HttpEventTransport("s", List.of(noSecret), RestClient.create(), json, Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class);
    }
}
