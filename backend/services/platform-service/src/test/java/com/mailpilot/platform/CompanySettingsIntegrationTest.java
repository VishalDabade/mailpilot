package com.mailpilot.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mailpilot.common.events.EventDispatcher;
import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.test.MailPilotIntegrationTest;
import com.mailpilot.common.test.TestJwt;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

/** Company settings (module 2.3) on real MySQL. */
@MailPilotIntegrationTest
class CompanySettingsIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    EventDispatcher dispatcher;

    @Autowired
    JdbcClient jdbc;

    private UUID provisioned(String timeZone, String locale) {
        UUID tenant = UuidV7.next();
        UUID owner = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "tenantId",
                tenant.toString(),
                "companyName",
                "Settings Co",
                "ownerUserId",
                owner.toString(),
                "timeZone",
                timeZone,
                "locale",
                locale);
        assertThat(dispatcher.dispatch(new EventEnvelope(
                        UuidV7.next(),
                        PlatformEvents.TENANT_SIGNUP_REQUESTED,
                        1,
                        Instant.now(),
                        "Tenant",
                        tenant,
                        tenant,
                        null,
                        owner,
                        "trace-settings",
                        json.valueToTree(payload))))
                .isEqualTo(1);
        return tenant;
    }

    private static String admin(UUID tenant) {
        return TestJwt.tenantUser(tenant)
                .perms("settings.view", "settings.manage")
                .bearer();
    }

    private JsonNode settings(UUID tenant) throws Exception {
        return json.readTree(
                        mvc.perform(get("/api/v1/platform/company-settings").header("Authorization", admin(tenant)))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString())
                .get("data");
    }

    private ObjectNode valid(long version) {
        ObjectNode body = json.createObjectNode();
        body.put("timeZone", "Europe/London");
        body.put("locale", "en-GB");
        body.put("currency", "gbp");
        body.put("dateFormat", "D MMM YYYY");
        body.put("defaultSenderName", "Settings Co News");
        body.put("defaultSenderEmail", "news@settings.example");
        body.put("defaultReplyTo", "hello@settings.example");
        body.put("footerText", "You get this because you signed up.");
        body.put("postalAddress", "1 High Street, London");
        body.put("complianceEmail", "privacy@settings.example");
        body.put("brandColor", "#1f6feb");
        body.put("version", version);
        return body;
    }

    @Test
    void newCompanyStartsFromItsSignUpRegionAndPlatformCurrency() throws Exception {
        UUID tenant = provisioned("Asia/Kolkata", "en-IN");
        JsonNode s = settings(tenant);
        String currency = jdbc.sql("SELECT default_currency FROM platform_setting WHERE id = 1")
                .query(String.class)
                .single();
        assertThat(s.get("timeZone").asText()).isEqualTo("Asia/Kolkata");
        assertThat(s.get("locale").asText()).isEqualTo("en-IN");
        assertThat(s.get("currency").asText()).isEqualTo(currency);
        assertThat(s.get("dateFormat").asText()).isEqualTo("DD/MM/YYYY");
        assertThat(s.get("defaultSenderEmail").isNull()).isTrue();
        assertThat(s.get("version").asLong()).isZero();
    }

    @Test
    void ownerSavesSettingsWhichAreAuditedAndAnnounced() throws Exception {
        UUID tenant = provisioned("Asia/Kolkata", "en");
        mvc.perform(put("/api/v1/platform/company-settings")
                        .header("Authorization", admin(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(valid(0).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currency").value("GBP"))
                .andExpect(jsonPath("$.data.brandColor").value("#1F6FEB"))
                .andExpect(jsonPath("$.data.version").value(1));
        JsonNode s = settings(tenant);
        assertThat(s.get("timeZone").asText()).isEqualTo("Europe/London");
        assertThat(s.get("postalAddress").asText()).isEqualTo("1 High Street, London");

        List<String> events = jdbc.sql(
                        "SELECT CAST(payload AS CHAR) FROM outbox_event WHERE tenant_id = ? AND event_type = ?")
                .params(UuidBytes.toBytes(tenant), PlatformEvents.COMPANY_SETTINGS_CHANGED)
                .query(String.class)
                .list();
        assertThat(events).hasSize(1);
        assertThat(json.readTree(events.get(0)).get("defaultSenderEmail").asText())
                .isEqualTo("news@settings.example");

        String audit = jdbc.sql(
                        "SELECT CAST(payload AS CHAR) FROM outbox_event WHERE tenant_id = ? AND event_type = 'AuditableActionPerformed'"
                                + " AND CAST(payload AS CHAR) LIKE '%company_settings.updated%'")
                .param(UuidBytes.toBytes(tenant))
                .query(String.class)
                .single();
        // Long texts are noted as changed, not copied into the audit log.
        assertThat(json.readTree(audit).at("/changes/postalAddress").asText()).isEqualTo("changed");
        assertThat(audit).doesNotContain("High Street");

        // Saving the same values again changes nothing and announces nothing.
        mvc.perform(put("/api/v1/platform/company-settings")
                        .header("Authorization", admin(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(valid(1).toString()))
                .andExpect(status().isOk());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM outbox_event WHERE tenant_id = ? AND event_type = ?")
                        .params(UuidBytes.toBytes(tenant), PlatformEvents.COMPANY_SETTINGS_CHANGED)
                        .query(Long.class)
                        .single())
                .isEqualTo(1L);
    }

    @Test
    void invalidFieldsAreReportedOneByOne() throws Exception {
        UUID tenant = provisioned("Asia/Kolkata", "en");
        ObjectNode bad = valid(0);
        bad.put("timeZone", "Mars/Base");
        bad.put("currency", "XYZQ");
        bad.put("dateFormat", "YY-M-D");
        bad.put("defaultSenderName", "Evil\r\nBcc: x@y.z");
        bad.put("defaultSenderEmail", "not-an-email");
        bad.put("brandColor", "blue");
        bad.put("footerText", "x".repeat(2001));
        bad.remove("version");
        mvc.perform(put("/api/v1/platform/company-settings")
                        .header("Authorization", admin(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bad.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.length()").value(8));
        assertThat(settings(tenant).get("version").asLong()).isZero();
    }

    @Test
    void staleVersionIsRefused() throws Exception {
        UUID tenant = provisioned("Asia/Kolkata", "en");
        mvc.perform(put("/api/v1/platform/company-settings")
                        .header("Authorization", admin(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(valid(0).toString()))
                .andExpect(status().isOk());
        mvc.perform(put("/api/v1/platform/company-settings")
                        .header("Authorization", admin(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(valid(0).put("currency", "USD").toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("STALE_VERSION"));
    }

    @Test
    void viewersCannotChangeAndCompaniesSeeOnlyTheirOwn() throws Exception {
        UUID tenant = provisioned("Asia/Kolkata", "en");
        UUID other = provisioned("America/New_York", "en-US");
        String viewer = TestJwt.tenantUser(tenant).perms("settings.view").bearer();
        mvc.perform(get("/api/v1/platform/company-settings").header("Authorization", viewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.timeZone").value("Asia/Kolkata"));
        mvc.perform(put("/api/v1/platform/company-settings")
                        .header("Authorization", viewer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(valid(0).toString()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/platform/company-settings")
                        .header("Authorization", TestJwt.tenantUser(tenant).bearer()))
                .andExpect(status().isForbidden());
        // Each company reads and writes its own row only.
        mvc.perform(put("/api/v1/platform/company-settings")
                        .header("Authorization", admin(other))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(valid(0).toString()))
                .andExpect(status().isOk());
        assertThat(settings(tenant).get("timeZone").asText()).isEqualTo("Asia/Kolkata");
        assertThat(settings(other).get("timeZone").asText()).isEqualTo("Europe/London");
    }
}
