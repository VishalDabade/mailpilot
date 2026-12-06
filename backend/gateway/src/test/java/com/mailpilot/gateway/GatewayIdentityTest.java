package com.mailpilot.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.common.test.TestJwt;
import java.io.IOException;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(GatewayTestSupport.class)
class GatewayIdentityTest {

    static final FakeDownstream DOWNSTREAM = start();

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.public-key-location", () -> "");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "hello");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", DOWNSTREAM::url);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/api/v1/hello/**");
        registry.add("spring.cloud.gateway.server.webflux.routes[1].id", () -> "down");
        registry.add("spring.cloud.gateway.server.webflux.routes[1].uri", GatewayIdentityTest::closedPortUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[1].predicates[0]", () -> "Path=/api/v1/down/**");
        registry.add("spring.cloud.gateway.server.webflux.routes[2].id", () -> "automation");
        registry.add("spring.cloud.gateway.server.webflux.routes[2].uri", DOWNSTREAM::url);
        registry.add(
                "spring.cloud.gateway.server.webflux.routes[2].predicates[0]", () -> "Path=/api/v1/automations/**");
    }

    @Test
    void unreachableServiceIs503InTheErrorEnvelope() {
        client.get()
                .uri("/api/v1/down/anything")
                .header("Authorization", TestJwt.tenantUser(UUID.randomUUID()).bearer())
                .exchange()
                .expectStatus()
                .isEqualTo(503)
                .expectBody()
                .jsonPath("$.error.code")
                .isEqualTo("SERVICE_UNAVAILABLE")
                .jsonPath("$.traceId")
                .isNotEmpty();
    }

    @Autowired
    WebTestClient client;

    @BeforeEach
    void reset() {
        DOWNSTREAM.reset();
    }

    @AfterAll
    static void stop() {
        DOWNSTREAM.close();
    }

    @Test
    void missingTokenIs401InTheErrorEnvelope() {
        client.get()
                .uri("/api/v1/hello/greetings")
                .exchange()
                .expectStatus()
                .isUnauthorized()
                .expectHeader()
                .exists("X-Correlation-Id")
                .expectBody()
                .jsonPath("$.error.code")
                .isEqualTo("UNAUTHENTICATED")
                .jsonPath("$.path")
                .isEqualTo("/api/v1/hello/greetings")
                .jsonPath("$.traceId")
                .isNotEmpty();
        assertThat(DOWNSTREAM.header("authorization")).isNull();
    }

    @Test
    void invalidSignatureIsRejected() {
        String forged = TestJwt.tenantUser(UUID.randomUUID()).sign();
        String tampered = forged.substring(0, forged.length() - 4) + "AAAA";
        client.get()
                .uri("/api/v1/hello/greetings")
                .header("Authorization", "Bearer " + tampered)
                .exchange()
                .expectStatus()
                .isUnauthorized();
    }

    @Test
    void spoofedIdentityHeadersAreReplacedFromTheToken() {
        UUID tenant = UUID.randomUUID();
        TestJwt.Builder token = TestJwt.tenantUser(tenant);
        client.get()
                .uri("/api/v1/hello/greetings")
                .header("Authorization", token.bearer())
                .header("X-Tenant-Id", UUID.randomUUID().toString())
                .header("X-User-Id", UUID.randomUUID().toString())
                .exchange()
                .expectStatus()
                .isOk();

        assertThat(DOWNSTREAM.hits()).as("forwarded exactly once").isEqualTo(1);
        assertThat(DOWNSTREAM.header("X-Tenant-Id")).isEqualTo(tenant.toString());
        assertThat(DOWNSTREAM.header("X-User-Id")).isEqualTo(token.userId().toString());
        assertThat(DOWNSTREAM.header("Authorization")).startsWith("Bearer ");
        assertThat(DOWNSTREAM.header("X-Correlation-Id")).isNotBlank();
    }

    @Test
    void featuresOutsideThePlanAreRefused() {
        UUID tenant = UUID.randomUUID();
        client.get()
                .uri("/api/v1/automations/journeys")
                .header(
                        "Authorization",
                        TestJwt.tenantUser(tenant).plan("STARTER", "forms").bearer())
                .exchange()
                .expectStatus()
                .isForbidden()
                .expectBody()
                .jsonPath("$.error.code")
                .isEqualTo("FEATURE_NOT_IN_PLAN");
        assertThat(DOWNSTREAM.hits()).isZero();

        client.get()
                .uri("/api/v1/automations/journeys")
                .header(
                        "Authorization",
                        TestJwt.tenantUser(tenant).plan("PRO", "automation").bearer())
                .exchange()
                .expectStatus()
                .isOk();
        // Staff are not limited by a company's plan; other paths are not gated.
        client.get()
                .uri("/api/v1/automations/journeys")
                .header("Authorization", TestJwt.platformUser().bearer())
                .exchange()
                .expectStatus()
                .isOk();
        client.get()
                .uri("/api/v1/hello/greetings")
                .header(
                        "Authorization",
                        TestJwt.tenantUser(tenant).plan("STARTER").bearer())
                .exchange()
                .expectStatus()
                .isOk();
        assertThat(DOWNSTREAM.hits()).isEqualTo(3);
    }

    @Test
    void workspaceMustBeInTheToken() {
        UUID ws = UUID.randomUUID();
        String bearer = TestJwt.tenantUser(UUID.randomUUID()).workspaces(ws).bearer();

        client.get()
                .uri("/api/v1/hello/greetings")
                .header("Authorization", bearer)
                .header("X-Workspace-Id", ws.toString())
                .exchange()
                .expectStatus()
                .isOk();
        assertThat(DOWNSTREAM.header("X-Workspace-Id")).isEqualTo(ws.toString());

        DOWNSTREAM.reset();
        client.get()
                .uri("/api/v1/hello/greetings")
                .header("Authorization", bearer)
                .header("X-Workspace-Id", UUID.randomUUID().toString())
                .exchange()
                .expectStatus()
                .isForbidden()
                .expectBody()
                .jsonPath("$.error.code")
                .isEqualTo("WORKSPACE_ACCESS_DENIED");
        assertThat(DOWNSTREAM.hits())
                .as("a rejected request is never forwarded")
                .isZero();
    }

    @Test
    void publicPathNeedsNoTokenAndCarriesNoIdentity() {
        client.get()
                .uri("/api/v1/hello/ping")
                .header("X-Tenant-Id", UUID.randomUUID().toString())
                .exchange()
                .expectStatus()
                .isOk()
                .expectHeader()
                .exists("RateLimit-Remaining");
        assertThat(DOWNSTREAM.header("X-Tenant-Id")).isNull();
        assertThat(DOWNSTREAM.hits()).isEqualTo(1);
    }

    @Test
    void unknownPathsOutsideTheApiAreDenied() {
        client.get().uri("/internal/secret").exchange().expectStatus().isUnauthorized();
    }

    private static String closedPortUrl() {
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
            return "http://localhost:" + socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static FakeDownstream start() {
        try {
            return new FakeDownstream();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
