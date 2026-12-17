package com.mailpilot.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.test.security.TestJwt;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

/** The company profile, display defaults and logo (F-04). */
class CompanySettingsIntegrationTest extends PlatformIntegrationTest {

    private static final String VIEW = "settings.company.view";
    private static final String UPDATE = "settings.company.update";

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H'};

    private final String admin = TestJwt.user().perms(VIEW, UPDATE).bearer();

    private JsonNode company() throws Exception {
        return call(get("/api/v1/platform/company").header("Authorization", admin), 200)
                .path("data");
    }

    private Map<String, Object> body(JsonNode current) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("version", current.path("version").asLong());
        body.put("name", "Acme Retail");
        body.put("website", "acme.example.com");
        body.put("industry", "RETAIL_ECOMMERCE");
        body.put(
                "address",
                Map.of(
                        "line1",
                        "12 MG Road",
                        "city",
                        "Pune",
                        "region",
                        "Maharashtra",
                        "postalCode",
                        "411001",
                        "country",
                        "IN"));
        body.put(
                "display",
                Map.of(
                        "timeZone",
                        "Asia/Kolkata",
                        "language",
                        "en-IN",
                        "dateFormat",
                        "DD_MMM_YYYY",
                        "timeFormat",
                        "H24"));
        return body;
    }

    private MockMultipartHttpServletRequestBuilder logoUpload(String name, byte[] content) {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/platform/company/logo");
        request.file(new MockMultipartFile("file", name, "image/png", content));
        request.with(r -> {
            r.setMethod("PUT");
            return r;
        });
        request.header("Authorization", admin);
        return request;
    }

    @Test
    void theSettingsStartFromConfigurationAndNeedThePermission() throws Exception {
        call(get("/api/v1/platform/company"), 401);
        call(
                get("/api/v1/platform/company")
                        .header("Authorization", TestJwt.user().bearer()),
                403);

        JsonNode company = call(
                        get("/api/v1/platform/company")
                                .header(
                                        "Authorization",
                                        TestJwt.user().perms(VIEW).bearer()),
                        200)
                .path("data");
        assertThat(company.path("display").path("timeZone").asText()).isNotBlank();
        call(
                withJson(
                        put("/api/v1/platform/company")
                                .header(
                                        "Authorization",
                                        TestJwt.user().perms(VIEW).bearer()),
                        body(company)),
                403);
    }

    @Test
    void anAdministratorChangesTheProfile() throws Exception {
        JsonNode saved = call(
                        withJson(put("/api/v1/platform/company").header("Authorization", admin), body(company())), 200)
                .path("data");

        assertThat(saved.path("name").asText()).isEqualTo("Acme Retail");
        assertThat(saved.path("website").asText()).isEqualTo("https://acme.example.com");
        assertThat(saved.path("address").path("country").asText()).isEqualTo("IN");
        assertThat(saved.path("display").path("dateFormat").asText()).isEqualTo("DD_MMM_YYYY");

        // The old version is refused now
        Map<String, Object> stale = body(company());
        stale.put("version", saved.path("version").asLong() - 1);
        call(withJson(put("/api/v1/platform/company").header("Authorization", admin), stale), 409);
    }

    @Test
    void everyWrongValueIsReportedAtOnce() throws Exception {
        Map<String, Object> wrong = body(company());
        wrong.put("website", "javascript:alert(1)");
        wrong.put("industry", "PIRACY");
        wrong.put("address", Map.of("country", "XX"));
        wrong.put(
                "display",
                Map.of(
                        "timeZone",
                        "Mars/Olympus",
                        "language",
                        "fr-FR",
                        "dateFormat",
                        "YYYY_MM_DD",
                        "timeFormat",
                        "H24"));

        JsonNode error = call(withJson(put("/api/v1/platform/company").header("Authorization", admin), wrong), 400)
                .path("error");
        assertThat(error.path("code").asText()).isEqualTo("VALIDATION_FAILED");
        assertThat(error.path("details").findValuesAsText("field"))
                .containsExactlyInAnyOrder(
                        "website", "industry", "address.country", "display.timeZone", "display.language");
    }

    @Test
    void theLogoIsAnImageOfAtMostOneMegabyte() throws Exception {
        JsonNode withLogo = call(logoUpload("logo.png", PNG), 200).path("data");
        assertThat(withLogo.path("hasLogo").asBoolean()).isTrue();

        MvcResult image = mvc.perform(get("/api/v1/platform/company/logo")
                        .header("Authorization", TestJwt.user().bearer()))
                .andReturn();
        assertThat(image.getResponse().getStatus()).isEqualTo(200);
        assertThat(image.getResponse().getContentType()).isEqualTo("image/png");
        assertThat(image.getResponse().getContentAsByteArray()).isEqualTo(PNG);

        // The bytes decide, not the name: an SVG with a .png name is refused
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>".getBytes();
        JsonNode refused = call(logoUpload("logo.png", svg), 400).path("error");
        assertThat(refused.path("code").asText()).isEqualTo("LOGO_TYPE_NOT_ALLOWED");

        byte[] big = Arrays.copyOf(PNG, 1024 * 1024 + 1);
        assertThat(call(logoUpload("big.png", big), 400)
                        .path("error")
                        .path("code")
                        .asText())
                .isEqualTo("LOGO_TOO_LARGE");

        // Replacing keeps exactly one file on disk; removing leaves none
        call(logoUpload("again.png", PNG), 200);
        assertThat(logoFiles()).isEqualTo(1);
        call(delete("/api/v1/platform/company/logo").header("Authorization", admin), 200);
        assertThat(logoFiles()).isZero();
        call(get("/api/v1/platform/company/logo").header("Authorization", admin), 404);
    }

    @Test
    void everyoneGetsTheListsOfAcceptedValues() throws Exception {
        JsonNode options = call(
                        get("/api/v1/platform/settings/options")
                                .header("Authorization", TestJwt.user().bearer()),
                        200)
                .path("data");
        assertThat(options.path("languages").findValuesAsText("value")).contains("en-IN", "hi-IN");
        assertThat(options.path("timeZones").toString())
                .contains("Asia/Kolkata", "UTC")
                .doesNotContain("SystemV");
        assertThat(options.path("countries").findValuesAsText("value")).contains("IN", "US");
    }

    private long logoFiles() throws Exception {
        try (Stream<java.nio.file.Path> files = Files.walk(storageRoot())) {
            return files.filter(Files::isRegularFile)
                    .filter(f -> f.toString().contains("company-logo"))
                    .count();
        }
    }
}
