package com.mailpilot.hello;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.test.MailPilotIntegrationTest;
import com.mailpilot.common.test.TestJwt;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Phase 0 exit checks for a service: envelope, JWT, permissions, identity consistency, tenant isolation. */
@MailPilotIntegrationTest
class GreetingApiIntegrationTest {

    private static final String GREETINGS = "/api/v1/hello/greetings";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    private static String writer(UUID tenant) {
        return TestJwt.tenantUser(tenant)
                .perms("hello.greeting.create", "hello.greeting.view")
                .bearer();
    }

    private String create(String bearer, String message) throws Exception {
        String body = mvc.perform(post(GREETINGS)
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"" + message + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(header().exists("X-Correlation-Id"))
                .andExpect(jsonPath("$.data.id", notNullValue()))
                .andExpect(jsonPath("$.data.message").value(message))
                .andExpect(jsonPath("$.traceId", notNullValue()))
                .andReturn()
                .getResponse()
                .getContentAsString();
        JsonNode node = json.readTree(body);
        return node.at("/data/id").asText();
    }

    @Test
    void publicPingNeedsNoToken() throws Exception {
        mvc.perform(get("/api/v1/hello/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ok"));
    }

    @Test
    void missingTokenGives401InErrorEnvelope() throws Exception {
        mvc.perform(get("/api/v1/hello/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.path").value("/api/v1/hello/me"))
                .andExpect(jsonPath("$.timestamp", notNullValue()));
    }

    @Test
    void expiredTokenIsRejected() throws Exception {
        String expired = TestJwt.tenantUser(UUID.randomUUID())
                .expiresAt(Instant.now().minusSeconds(3600))
                .bearer();
        mvc.perform(get("/api/v1/hello/me").header("Authorization", expired)).andExpect(status().isUnauthorized());
    }

    @Test
    void meShowsTheTokenIdentity() throws Exception {
        UUID tenant = UUID.randomUUID();
        TestJwt.Builder token = TestJwt.tenantUser(tenant);
        mvc.perform(get("/api/v1/hello/me").header("Authorization", token.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(token.userId().toString()))
                .andExpect(jsonPath("$.data.tenantId").value(tenant.toString()))
                .andExpect(jsonPath("$.data.userType").value("TENANT"));
    }

    @Test
    void createListAndGetWithinOneTenant() throws Exception {
        String bearer = writer(UUID.randomUUID());
        String id = create(bearer, "Hello MailPilot");

        mvc.perform(get(GREETINGS + "/" + id).header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.message").value("Hello MailPilot"))
                .andExpect(jsonPath("$.data.version").value(0));

        mvc.perform(get(GREETINGS).header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.meta.totalElements").value(1))
                .andExpect(jsonPath("$.meta.first").value(true))
                .andExpect(jsonPath("$.meta.hasNext").value(false));
    }

    @Test
    void anotherTenantCannotSeeOrReadTheRecord() throws Exception {
        String id = create(writer(UUID.randomUUID()), "Tenant A secret");
        String otherTenant = writer(UUID.randomUUID());

        mvc.perform(get(GREETINGS + "/" + id).header("Authorization", otherTenant))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
        mvc.perform(get(GREETINGS).header("Authorization", otherTenant))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));
    }

    @Test
    void missingPermissionGives403() throws Exception {
        String viewer = TestJwt.tenantUser(UUID.randomUUID())
                .perms("hello.greeting.view")
                .bearer();
        mvc.perform(post(GREETINGS)
                        .header("Authorization", viewer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"x\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("PERMISSION_DENIED"));
    }

    @Test
    void scopedPermissionIsAccepted() throws Exception {
        String scoped = TestJwt.tenantUser(UUID.randomUUID())
                .permScopes("hello.greeting.view@TEAM")
                .bearer();
        mvc.perform(get(GREETINGS).header("Authorization", scoped)).andExpect(status().isOk());
    }

    @Test
    void validationErrorsListTheFields() throws Exception {
        mvc.perform(post(GREETINGS)
                        .header("Authorization", writer(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details[0].field").value("message"))
                .andExpect(jsonPath("$.error.details[0].message").value("Enter a message."));
    }

    @Test
    void invalidPageSizeIsAValidationError() throws Exception {
        mvc.perform(get(GREETINGS).param("size", "1000").header("Authorization", writer(UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
    }

    @Test
    void tenantHeaderThatDiffersFromTokenIsRejected() throws Exception {
        mvc.perform(get(GREETINGS)
                        .header("Authorization", writer(UUID.randomUUID()))
                        .header("X-Tenant-Id", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("TENANT_MISMATCH"));
    }

    @Test
    void userHeaderThatDiffersFromTokenIsRejected() throws Exception {
        mvc.perform(get(GREETINGS)
                        .header("Authorization", writer(UUID.randomUUID()))
                        .header("X-User-Id", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("IDENTITY_MISMATCH"));
    }

    @Test
    void workspaceOutsideTheTokenIsRejected() throws Exception {
        UUID allowed = UUID.randomUUID();
        String bearer = TestJwt.tenantUser(UUID.randomUUID())
                .perms("hello.greeting.view")
                .workspaces(allowed)
                .bearer();
        mvc.perform(get(GREETINGS).header("Authorization", bearer).header("X-Workspace-Id", allowed.toString()))
                .andExpect(status().isOk());
        mvc.perform(get(GREETINGS)
                        .header("Authorization", bearer)
                        .header("X-Workspace-Id", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("WORKSPACE_ACCESS_DENIED"));
    }

    @Test
    void correlationIdFromTheGatewayIsKept() throws Exception {
        mvc.perform(get("/api/v1/hello/ping").header("X-Correlation-Id", "abc12345-trace"))
                .andExpect(header().string("X-Correlation-Id", "abc12345-trace"))
                .andExpect(jsonPath("$.traceId").value("abc12345-trace"));
    }
}
