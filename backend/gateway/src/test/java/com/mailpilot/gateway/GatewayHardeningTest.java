package com.mailpilot.gateway;

import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/** Rate limiting is per authenticated user: one user hitting the limit does not block another. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "mailpilot.gateway.rate-limit.requests-per-window=5",
            "mailpilot.gateway.rate-limit.window=60s",
            "mailpilot.gateway.rate-limit.strict-requests-per-window=2",
        })
class GatewayHardeningTest {

    static final StubService SERVICE = new StubService("identity-service");

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) {
        registry.add("mailpilot.gateway.jwt.public-key-location", GatewayTokens::publicKeyLocation);
        registry.add("mailpilot.gateway.routes.identity.uri", SERVICE::url);
        registry.add("mailpilot.gateway.routes.public.path-prefix", () -> "/api/v1/public");
        registry.add("mailpilot.gateway.routes.public.uri", SERVICE::url);
    }

    @AfterAll
    static void stop() {
        SERVICE.close();
    }

    @Autowired
    private WebTestClient web;

    @Test
    void limitsEachUserSeparately() {
        String alice = GatewayTokens.user(UUID.randomUUID());
        String bob = GatewayTokens.user(UUID.randomUUID());

        for (int i = 1; i <= 5; i++) {
            call(alice).expectStatus().isOk();
        }
        call(alice)
                .expectStatus()
                .isEqualTo(429)
                .expectHeader()
                .exists("Retry-After")
                .expectHeader()
                .valueEquals("X-RateLimit-Remaining", "0")
                .expectBody()
                .jsonPath("$.error.code")
                .isEqualTo("RATE_LIMITED")
                .jsonPath("$.traceId")
                .isNotEmpty();

        call(bob).expectStatus().isOk();
        web.get().uri("/actuator/health").exchange().expectStatus().isOk();
    }

    /** Pages reached from emails (unsubscribe) need no login, and have a stricter limit per address. */
    @Test
    void publicPagesNeedNoLoginAndHaveAStricterLimit() {
        for (int i = 1; i <= 2; i++) {
            web.get()
                    .uri("/api/v1/public/unsubscribe/abc")
                    .exchange()
                    .expectStatus()
                    .isOk();
        }
        web.get()
                .uri("/api/v1/public/preferences/abc")
                .exchange()
                .expectStatus()
                .isEqualTo(429)
                .expectHeader()
                .exists("Retry-After");
    }

    private WebTestClient.ResponseSpec call(String token) {
        return web.get()
                .uri("/api/v1/identity/users")
                .header(HttpHeaders.AUTHORIZATION, token)
                .exchange();
    }
}
