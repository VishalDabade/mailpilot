package com.mailpilot.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.test.security.TestJwt;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Personal display preferences: each one empty follows the company (F-04). */
class PreferencesIntegrationTest extends PlatformIntegrationTest {

    private JsonNode preferences(String token) throws Exception {
        return call(get("/api/v1/platform/me/preferences").header("Authorization", token), 200)
                .path("data");
    }

    private JsonNode choose(String token, long version, String timeZone, String language, int status) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("version", version);
        body.put("timeZone", timeZone);
        body.put("language", language);
        return call(withJson(put("/api/v1/platform/me/preferences").header("Authorization", token), body), status);
    }

    @Test
    void withoutOwnChoicesTheCompanyDefaultsApply() throws Exception {
        String me = TestJwt.user().bearer();
        JsonNode p = preferences(me);

        assertThat(p.path("own").path("timeZone").isNull()).isTrue();
        assertThat(p.path("effective")).isEqualTo(p.path("company"));
        assertThat(p.path("companyName").asText()).isNotBlank();
        assertThat(p.path("version").asLong()).isZero();
        call(get("/api/v1/platform/me/preferences"), 401);
    }

    @Test
    void ownChoicesOverrideAndEmptyOnesFollowTheCompany() throws Exception {
        String me = TestJwt.user().bearer();
        JsonNode saved = choose(me, 0, "America/New_York", "", 200).path("data");

        assertThat(saved.path("effective").path("timeZone").asText()).isEqualTo("America/New_York");
        assertThat(saved.path("own").path("language").isNull()).isTrue();
        assertThat(saved.path("effective").path("language").asText())
                .isEqualTo(saved.path("company").path("language").asText());

        // Someone else's preferences are their own
        assertThat(preferences(TestJwt.user().bearer())
                        .path("own")
                        .path("timeZone")
                        .isNull())
                .isTrue();

        // Back to the company default
        JsonNode reset =
                choose(me, saved.path("version").asLong(), null, null, 200).path("data");
        assertThat(reset.path("effective")).isEqualTo(reset.path("company"));

        // A stale version is refused
        choose(me, saved.path("version").asLong(), "UTC", null, 409);
    }

    @Test
    void onlyKnownValuesAreAccepted() throws Exception {
        JsonNode error = choose(TestJwt.user().bearer(), 0, "Asia/Atlantis", "xx-YY", 400)
                .path("error");
        assertThat(error.path("details").findValuesAsText("field")).containsExactlyInAnyOrder("timeZone", "language");
    }
}
