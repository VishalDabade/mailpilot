package com.mailpilot.audience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.audience.campaign.application.UnsubscribeLinks;
import com.mailpilot.audience.contact.application.EmailEngagement;
import com.mailpilot.common.crypto.UnsubscribeTokens;
import com.mailpilot.common.test.security.TestJwt;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

/** Contact, list and group reports (T-03). */
class ReportIntegrationTest extends AudienceIntegrationTest {

    private static final String BASE = "/api/v1/audience";
    private static final String ZONE = "Asia/Kolkata";

    @Autowired
    private EmailEngagement engagement;

    private final String reporter = TestJwt.user()
            .perms("analytics.report.view", "analytics.report.export")
            .bearer();

    private String contact(String name) throws Exception {
        return call(
                        withJson(
                                post(BASE + "/contacts").header("Authorization", token()),
                                newContact(Map.of("email", email(name), "firstName", name))),
                        201)
                .path("data")
                .path("id")
                .asText();
    }

    private String create(String kind, String name) throws Exception {
        return call(withJson(post(BASE + "/" + kind).header("Authorization", token()), Map.of("name", name)), 201)
                .path("data")
                .path("id")
                .asText();
    }

    private void engaged(String contactId, String kind) {
        engagement.record(new EmailEngagement.Engaged(
                UUID.fromString(contactId),
                UUID.randomUUID(),
                "Sale",
                UUID.randomUUID(),
                kind,
                null,
                null,
                null,
                Instant.now(),
                null));
    }

    private static JsonNode row(JsonNode rows, String id) {
        for (JsonNode r : rows) {
            if (r.path("id").asText().equals(id)) {
                return r;
            }
        }
        throw new AssertionError("no row " + id);
    }

    @Test
    void contactListAndGroupReportsCountGrowthAndEngagement() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        String a = contact("ra" + run);
        String b = contact("rb" + run);
        String c = contact("rc" + run);
        String list = create("lists", "Report list " + run);
        String group = create("groups", "Report group " + run);
        call(
                withJson(
                        post(BASE + "/lists/" + list + "/contacts").header("Authorization", token()),
                        Map.of("contactIds", List.of(a, b, c))),
                200);
        call(
                withJson(
                        post(BASE + "/groups/" + group + "/contacts").header("Authorization", token()),
                        Map.of("contactIds", List.of(a))),
                200);
        engaged(a, "OPEN");
        engaged(a, "CLICK");
        engaged(b, "OPEN");
        String token = new UnsubscribeTokens("local-dev-unsubscribe-link-secret")
                .create(UUID.fromString(c), UUID.randomUUID());
        call(post("/unsubscribe/" + token).contentType("application/x-www-form-urlencoded"), 200);
        // the unsubscribe from a campaign email is told to delivery-service, for the campaign report
        assertThat(jdbc.queryForObject(
                        "select count(*) from audience_outbox_event where event_type = ? and payload::text like ?",
                        Long.class,
                        UnsubscribeLinks.UNSUBSCRIBED,
                        "%" + c + "%"))
                .isEqualTo(1);

        String today = LocalDate.now(ZoneId.of(ZONE)).toString();
        String period = "?from=" + LocalDate.parse(today).minusDays(29) + "&to=" + today + "&tz=" + ZONE;
        JsonNode r = call(
                        get(BASE + "/reports/contacts" + period + "&listId=" + list)
                                .header("Authorization", reporter),
                        200)
                .path("data");
        JsonNode s = r.path("summary");
        assertThat(s.path("total").asLong()).isEqualTo(3);
        assertThat(s.path("added").asLong()).isEqualTo(3);
        assertThat(s.path("unsubscribed").asLong()).isEqualTo(1);
        assertThat(s.path("byStatus").path("UNSUBSCRIBED").asLong()).isEqualTo(1);
        assertThat(s.path("active").asLong()).isEqualTo(2);
        assertThat(r.path("days")).hasSize(30);
        JsonNode last = r.path("days").get(29);
        assertThat(last.path("date").asText()).isEqualTo(today);
        assertThat(last.path("added").asLong()).isEqualTo(3);
        assertThat(last.path("total").asLong()).isEqualTo(3);
        assertThat(r.path("sources").get(0).path("source").asText()).isEqualTo("MANUAL");

        JsonNode inGroup = call(
                        get(BASE + "/reports/contacts" + period + "&groupId=" + group)
                                .header("Authorization", reporter),
                        200)
                .path("data")
                .path("summary");
        assertThat(inGroup.path("total").asLong()).isEqualTo(1);
        assertThat(inGroup.path("activeRate").asDouble()).isEqualTo(1.0);
        assertThat(call(
                                get(BASE + "/reports/contacts" + period + "&listId=" + list + "&source=IMPORT")
                                        .header("Authorization", reporter),
                                200)
                        .path("data")
                        .path("summary")
                        .path("total")
                        .asLong())
                .isZero();
        call(get(BASE + "/reports/contacts" + period + "&source=PIGEON").header("Authorization", reporter), 400);
        call(get(BASE + "/reports/contacts?from=2026-02-01&to=2026-01-01").header("Authorization", reporter), 400);

        JsonNode l = row(
                call(get(BASE + "/reports/lists" + period).header("Authorization", reporter), 200)
                        .path("data"),
                list);
        assertThat(l.path("members").asLong()).isEqualTo(3);
        assertThat(l.path("added").asLong()).isEqualTo(3);
        assertThat(l.path("active").asLong()).isEqualTo(2);
        assertThat(l.path("opened").asLong()).isEqualTo(2);
        assertThat(l.path("clicked").asLong()).isEqualTo(1);
        JsonNode g = row(
                call(get(BASE + "/reports/groups" + period).header("Authorization", reporter), 200)
                        .path("data"),
                group);
        assertThat(g.path("members").asLong()).isEqualTo(1);
        assertThat(g.path("status").asText()).isEqualTo("ACTIVE");

        MvcResult csv = mvc.perform(get(BASE + "/reports/lists/export" + period).header("Authorization", reporter))
                .andReturn();
        assertThat(csv.getResponse().getStatus()).isEqualTo(200);
        assertThat(csv.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("List,Members,Added in the period,Active members,Active %,Emails opened,Links clicked")
                .contains("Report list " + run + ",3,3,2,66.67,2,1");
        MvcResult days = mvc.perform(get(BASE + "/reports/contacts/export" + period + "&listId=" + list)
                        .header("Authorization", reporter))
                .andReturn();
        assertThat(days.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains(today + ",3,0,1,3");
        String viewer = TestJwt.user().perms("analytics.report.view").bearer();
        assertThat(mvc.perform(get(BASE + "/reports/groups/export" + period).header("Authorization", viewer))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isEqualTo(403);
        call(get(BASE + "/reports/lists" + period).header("Authorization", token()), 403);
    }

    @Test
    void aReplyGoesOnTheContactsTimelineWithItsSubject() throws Exception {
        String a = contact("rp" + UUID.randomUUID().toString().substring(0, 6));
        engagement.record(new EmailEngagement.Engaged(
                UUID.fromString(a),
                UUID.randomUUID(),
                "Sale",
                UUID.randomUUID(),
                "REPLY",
                null,
                null,
                null,
                Instant.now(),
                "Re: Sale"));
        JsonNode items = call(get(BASE + "/contacts/" + a + "/activity").header("Authorization", token()), 200)
                .path("data")
                .path("items");
        JsonNode replied = null;
        for (JsonNode i : items) {
            if (i.path("type").asText().equals("EMAIL_REPLIED")) {
                replied = i;
            }
        }
        assertThat(replied).as(items.toString()).isNotNull();
        assertThat(replied.path("details").path("campaignName").asText()).isEqualTo("Sale");
        assertThat(replied.path("details").path("subject").asText()).isEqualTo("Re: Sale");
    }

    @Test
    void dashboardShowsContactFiguresAndRecentActivityToThoseWhoMaySeeContacts() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        String a = contact("da" + run);
        engaged(a, "OPEN");
        String today = LocalDate.now(ZoneId.of(ZONE)).toString();
        String period = "?from=" + LocalDate.parse(today).minusDays(6) + "&to=" + today + "&tz=" + ZONE;

        String figures = TestJwt.user().perms("dashboard.overview.view").bearer();
        JsonNode d = call(get(BASE + "/dashboard" + period).header("Authorization", figures), 200)
                .path("data");
        assertThat(d.path("summary").path("total").asLong()).isPositive();
        assertThat(d.path("summary").path("added").asLong()).isPositive();
        assertThat(d.path("days")).hasSize(7);
        assertThat(d.path("counts").has("lists")).isTrue();
        assertThat(d.path("counts").path("segments").asLong()).isNotNegative();
        // without seeing contacts, no activity naming them
        assertThat(d.path("recent").isNull()).isTrue();

        String withContacts = TestJwt.user()
                .perms("dashboard.overview.view", "audience.contact.view")
                .bearer();
        JsonNode recent = call(get(BASE + "/dashboard" + period).header("Authorization", withContacts), 200)
                .path("data")
                .path("recent");
        assertThat(recent.size()).isBetween(1, 8);
        JsonNode first = recent.get(0);
        assertThat(first.path("contactId").asText()).isEqualTo(a);
        assertThat(first.path("type").asText()).isEqualTo("EMAIL_OPENED");
        assertThat(first.path("details").path("campaignName").asText()).isEqualTo("Sale");
        // OWN scope: only one's own contacts (this person created none)
        String own = TestJwt.user()
                .perms("dashboard.overview.view", "audience.contact.view")
                .scopes("audience.contact.view@OWN")
                .bearer();
        assertThat(call(get(BASE + "/dashboard" + period).header("Authorization", own), 200)
                        .path("data")
                        .path("recent"))
                .isEmpty();

        call(get(BASE + "/dashboard" + period).header("Authorization", reporter), 403);
        call(get(BASE + "/dashboard?from=2026-02-01&to=2026-01-01").header("Authorization", figures), 400);
    }
}
