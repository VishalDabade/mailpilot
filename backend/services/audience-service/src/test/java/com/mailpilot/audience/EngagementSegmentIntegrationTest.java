package com.mailpilot.audience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.audience.contact.application.EmailEngagement;
import com.mailpilot.audience.engagement.application.EngagementLog;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Engagement conditions in segments (T-04): campaigns sent, opened and clicked, within or not within the
 * last days, none of the last campaigns, and links clicked.
 */
class EngagementSegmentIntegrationTest extends AudienceIntegrationTest {

    private static final String BASE = "/api/v1/audience";
    private static final String SEGMENTS = BASE + "/segments";

    @Autowired
    private EngagementLog log;

    @Autowired
    private EmailEngagement engagement;

    private String company;

    private String contact(String name) throws Exception {
        return call(
                        withJson(
                                post(BASE + "/contacts").header("Authorization", token()),
                                newContact(Map.of("email", email(name), "company", company))),
                        201)
                .path("data")
                .path("id")
                .asText();
    }

    private static Map<String, Object> rule(String field, String op, String... values) {
        return Map.of("field", field, "op", op, "values", List.of(values));
    }

    /** The contacts of this run (by their company) that also meet the condition. */
    private List<String> matching(Map<String, Object> condition) throws Exception {
        JsonNode r = preview(condition, 200);
        List<String> ids = new ArrayList<>();
        r.path("data").path("contacts").forEach(c -> ids.add(c.path("id").asText()));
        return ids;
    }

    private JsonNode preview(Map<String, Object> condition, int status) throws Exception {
        Map<String, Object> definition =
                Map.of("match", "ALL", "conditions", List.of(rule("company", "IS", company), condition));
        return call(
                withJson(
                        post(SEGMENTS + "/preview?size=50").header("Authorization", token()),
                        Map.of("definition", definition)),
                status);
    }

    private void engaged(String contact, UUID campaign, String name, String kind, String url, Instant at) {
        engagement.record(new EmailEngagement.Engaged(
                UUID.fromString(contact), campaign, name, UUID.randomUUID(), kind, url, null, null, at, null));
    }

    @Test
    void segmentsPickContactsByCampaignsSentOpenedAndClicked() throws Exception {
        company = "Engaged " + UUID.randomUUID().toString().substring(0, 8);
        String a = contact("ea" + company.hashCode());
        String b = contact("eb" + company.hashCode());
        String c = contact("ec" + company.hashCode());
        String d = contact("ed" + company.hashCode());
        String e = contact("ee" + company.hashCode());
        Instant now = Instant.now();
        Instant before = now.minus(Duration.ofDays(40));
        UUID sale = UUID.randomUUID();
        UUID old = UUID.randomUUID();
        // the old campaign went to d forty days ago, who opened it; the sale went to a, b and c today
        log.campaign(old, "Autumn " + company, before);
        log.sent(old, List.of(UUID.fromString(d)), before);
        engaged(d, old, "Autumn " + company, "OPEN", null, before);
        log.campaign(sale, "Sale " + company, now);
        log.sent(sale, List.of(UUID.fromString(a), UUID.fromString(b), UUID.fromString(c)), now);
        engaged(a, sale, "Sale " + company, "OPEN", null, now);
        engaged(a, sale, "Sale " + company, "CLICK", "https://shop.example/Sale?utm=x", now);
        // repeated events change nothing
        engaged(a, sale, "Sale " + company, "CLICK", "https://shop.example/Sale?utm=x", now);

        assertThat(matching(rule("emailOpened", "IN", sale.toString()))).containsExactly(a);
        assertThat(matching(rule("emailOpened", "NOT_IN", sale.toString()))).containsExactlyInAnyOrder(b, c);
        assertThat(matching(rule("emailClicked", "IN", sale.toString(), old.toString())))
                .containsExactly(a);
        assertThat(matching(rule("emailClicked", "NOT_IN", old.toString()))).containsExactly(d);
        assertThat(matching(rule("emailOpened", "IN_LAST", "30"))).containsExactly(a);
        assertThat(matching(rule("emailOpened", "NOT_IN_LAST", "30"))).containsExactlyInAnyOrder(b, c, d, e);
        assertThat(matching(rule("emailOpened", "NONE_OF_LAST", "1"))).containsExactlyInAnyOrder(b, c);
        assertThat(matching(rule("emailSent", "IN_LAST", "30"))).containsExactlyInAnyOrder(a, b, c);
        assertThat(matching(rule("emailSent", "IN_LAST", "60"))).containsExactlyInAnyOrder(a, b, c, d);
        assertThat(matching(rule("emailSent", "IS_EMPTY"))).containsExactly(e);
        assertThat(matching(rule("emailOpened", "IS_EMPTY"))).containsExactlyInAnyOrder(b, c, e);
        assertThat(matching(rule("emailClicked", "IS_NOT_EMPTY"))).containsExactly(a);
        assertThat(matching(rule("linkClicked", "CONTAINS", "sale"))).containsExactly(a);
        assertThat(matching(rule("linkClicked", "IS", "HTTPS://shop.example/sale?utm=x")))
                .containsExactly(a);
        assertThat(matching(rule("linkClicked", "NOT_CONTAINS", "sale"))).containsExactlyInAnyOrder(b, c, d, e);

        // the campaigns to choose from, latest first, and the fields offered
        JsonNode campaigns = call(get(SEGMENTS + "/campaigns").header("Authorization", token()), 200)
                .path("data");
        List<String> names = campaigns.findValuesAsText("name");
        assertThat(names).contains("Sale " + company, "Autumn " + company);
        assertThat(names.indexOf("Sale " + company)).isLessThan(names.indexOf("Autumn " + company));
        JsonNode fields = call(get(SEGMENTS + "/fields").header("Authorization", token()), 200)
                .path("data");
        assertThat(fields.findValuesAsText("key")).contains("emailSent", "emailOpened", "emailClicked", "linkClicked");

        // a segment on engagement is saved; rules that make no sense are refused
        call(
                withJson(
                        post(SEGMENTS).header("Authorization", token()),
                        Map.of(
                                "name",
                                "Did not open " + company,
                                "kind",
                                "DYNAMIC",
                                "definition",
                                Map.of(
                                        "match",
                                        "ALL",
                                        "conditions",
                                        List.of(rule("emailOpened", "NOT_IN", sale.toString()))))),
                201);
        JsonNode unknown = call(
                withJson(
                        post(SEGMENTS).header("Authorization", token()),
                        Map.of(
                                "name",
                                "Unknown " + company,
                                "kind",
                                "DYNAMIC",
                                "definition",
                                Map.of(
                                        "match",
                                        "ALL",
                                        "conditions",
                                        List.of(rule(
                                                "emailOpened",
                                                "IN",
                                                UUID.randomUUID().toString()))))),
                422);
        assertThat(unknown.path("error").path("code").asText()).isEqualTo("UNKNOWN_REFERENCE");
        preview(rule("emailOpened", "IN", "not-a-campaign"), 422);
        preview(rule("emailOpened", "NONE_OF_LAST", "500"), 422);
        preview(rule("emailSent", "NOT_IN", sale.toString()), 422);
        preview(rule("linkClicked", "IS_EMPTY"), 422);
    }
}
