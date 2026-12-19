package com.mailpilot.campaign;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.test.db.MailPilotIntegrationTest;
import com.mailpilot.common.test.security.TestJwt;
import com.mailpilot.common.test.security.TestJwtConfiguration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Campaign drafts against real PostgreSQL: sections, checklist, copies, archive, delete and OWN scope. */
@MailPilotIntegrationTest(
        properties = {
            "mailpilot.test.database=mailpilot_campaign_test",
            "mailpilot.events.dispatcher-enabled=false",
            "mailpilot.campaign.scheduler-enabled=false",
            "spring.flyway.clean-disabled=false",
        })
@AutoConfigureMockMvc
@Import({TestJwtConfiguration.class, CampaignIntegrationTest.CleanDatabase.class})
class CampaignIntegrationTest {

    private static final String BASE = "/api/v1/campaigns";
    private static final String[] ALL = {
        "campaign.campaign.view", "campaign.campaign.create", "campaign.campaign.update", "campaign.campaign.delete"
    };

    @TestConfiguration
    static class CleanDatabase {
        @Bean
        FlywayMigrationStrategy cleanThenMigrate() {
            return (Flyway flyway) -> {
                flyway.clean();
                flyway.migrate();
            };
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Autowired
    private com.mailpilot.campaign.campaign.application.CampaignService service;

    private final String manager = TestJwt.user()
            .name("Mia Manager")
            .email("mia@example.com")
            .perms(ALL)
            .bearer();

    private JsonNode call(MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus())
                .as(result.getResponse().getContentAsString())
                .isEqualTo(expectedStatus);
        String body = result.getResponse().getContentAsString();
        return body.isEmpty() ? null : json.readTree(body);
    }

    private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder r, Object body)
            throws Exception {
        return r.header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body));
    }

    private static String code(JsonNode error) {
        return error.path("error").path("code").asText();
    }

    private JsonNode update(String token, String id, long version, Map<String, Object> sections, int status)
            throws Exception {
        Map<String, Object> body = new HashMap<>(sections);
        body.put("version", version);
        return call(as(token, put(BASE + "/" + id), body), status);
    }

    @Test
    void draftsAreBuiltSectionBySection() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        JsonNode c = call(as(manager, post(BASE), Map.of("name", "Winter sale " + run)), 201)
                .path("data");
        String id = c.path("id").asText();
        assertThat(c.path("status").asText()).isEqualTo("DRAFT");
        assertThat(c.path("sendMode").asText()).isEqualTo("NOW");
        assertThat(c.path("done").asInt()).as("send now counts as chosen").isEqualTo(1);
        assertThat(call(as(manager, post(BASE), Map.of()), 201)
                        .path("data")
                        .path("name")
                        .asText())
                .isEqualTo("Untitled campaign");

        // To: lists, groups and segments, and ones left out
        UUID list = UUID.randomUUID();
        UUID group = UUID.randomUUID();
        Map<String, Object> audience = Map.of("lists", List.of(list, list), "excludeGroups", List.of(group));
        JsonNode to = update(
                        manager,
                        id,
                        c.path("version").asLong(),
                        Map.of("recipients", Map.of("audience", audience, "estimate", 120, "summary", "1 list")),
                        200)
                .path("data");
        assertThat(to.path("recipients").path("lists").size()).as("each once").isEqualTo(1);
        assertThat(to.path("recipientsEstimate").asInt()).isEqualTo(120);
        assertThat(to.path("checklist").path("to").asBoolean()).isTrue();
        assertThat(code(update(
                        manager,
                        id,
                        to.path("version").asLong(),
                        Map.of(
                                "recipients",
                                Map.of("audience", Map.of("lists", List.of(list), "excludeLists", List.of(list)))),
                        422)))
                .isEqualTo("SENT_AND_LEFT_OUT");

        // From, subject, content
        UUID sender = UUID.randomUUID();
        UUID content = UUID.randomUUID();
        JsonNode filled = update(
                        manager,
                        id,
                        to.path("version").asLong(),
                        Map.of(
                                "from",
                                Map.of("senderId", sender, "name", "Acme News", "email", "news@acme.example"),
                                "subject",
                                Map.of("subject", "  Hello {{first_name}}  ", "previewText", "Big savings inside"),
                                "content",
                                Map.of("contentId", content),
                                "tracking",
                                Map.of("clicks", false)),
                        200)
                .path("data");
        assertThat(filled.path("subject").asText()).isEqualTo("Hello {{first_name}}");
        assertThat(filled.path("tracking").path("opens").asBoolean())
                .as("on unless switched off")
                .isTrue();
        assertThat(filled.path("tracking").path("clicks").asBoolean()).isFalse();
        assertThat(filled.path("done").asInt()).isEqualTo(5);
        assertThat(filled.path("updatedByName").asText()).isEqualTo("Mia Manager");
        assertThat(code(update(
                        manager,
                        id,
                        filled.path("version").asLong(),
                        Map.of("subject", Map.of("subject", "x".repeat(151))),
                        422)))
                .isEqualTo("TOO_LONG");
        assertThat(code(update(manager, id, 0, Map.of("setup", Map.of("name", "Old")), 409)))
                .isEqualTo("VERSION_CONFLICT");

        // send time: a scheduled time needs a time zone and to be ahead
        long v = filled.path("version").asLong();
        Map<String, Object> soon = Map.of(
                "mode",
                "SCHEDULED",
                "scheduledAt",
                Instant.now().plusSeconds(60).toString(),
                "timeZone",
                "Asia/Kolkata");
        assertThat(code(update(manager, id, v, Map.of("sendTime", soon), 422))).isEqualTo("TIME_TOO_SOON");
        Map<String, Object> badZone = Map.of(
                "mode",
                "SCHEDULED",
                "scheduledAt",
                Instant.now().plus(1, ChronoUnit.DAYS).toString(),
                "timeZone",
                "Mars/Base");
        assertThat(code(update(manager, id, v, Map.of("sendTime", badZone), 422)))
                .isEqualTo("INVALID_TIME_ZONE");
        JsonNode scheduled = update(
                        manager,
                        id,
                        v,
                        Map.of(
                                "sendTime",
                                Map.of(
                                        "mode",
                                        "SCHEDULED",
                                        "scheduledAt",
                                        Instant.now().plus(1, ChronoUnit.DAYS).toString(),
                                        "timeZone",
                                        "Asia/Kolkata")),
                        200)
                .path("data");
        assertThat(scheduled.path("sendMode").asText()).isEqualTo("SCHEDULED");
        assertThat(scheduled.path("status").asText())
                .as("still a draft until D-06")
                .isEqualTo("DRAFT");

        // list and search
        JsonNode found = call(get(BASE + "?q=" + run).header("Authorization", manager), 200)
                .path("data");
        assertThat(found.size()).isEqualTo(1);
        assertThat(call(get(BASE + "?q=savings").header("Authorization", manager), 200)
                        .path("data")
                        .size())
                .as("searches subjects too")
                .isZero();
        call(get(BASE + "?filter=status:eq:SOMETHING").header("Authorization", manager), 400);

        // duplicate: everything but the email (copied by the caller) and the schedule
        UUID contentCopy = UUID.randomUUID();
        JsonNode copy = call(as(manager, post(BASE + "/" + id + "/copy"), Map.of("contentId", contentCopy)), 201)
                .path("data");
        assertThat(copy.path("name").asText()).isEqualTo("Copy of Winter sale " + run);
        assertThat(copy.path("subject").asText()).isEqualTo("Hello {{first_name}}");
        assertThat(copy.path("contentId").asText()).isEqualTo(contentCopy.toString());
        assertThat(copy.path("sendMode").asText()).isEqualTo("NOW");
        assertThat(copy.path("recipients").path("lists").get(0).asText()).isEqualTo(list.toString());

        // archive: out of the list and read-only, until restored
        JsonNode archived = call(as(manager, put(BASE + "/" + id + "/archived"), Map.of("archived", true)), 200)
                .path("data");
        assertThat(archived.path("archived").asBoolean()).isTrue();
        assertThat(call(get(BASE + "?q=" + run).header("Authorization", manager), 200)
                        .path("data")
                        .size())
                .as("only the copy")
                .isEqualTo(1);
        assertThat(call(get(BASE + "?q=" + run + "&filter=status:eq:ARCHIVED").header("Authorization", manager), 200)
                        .path("data")
                        .size())
                .isEqualTo(1);
        assertThat(code(update(
                        manager, id, archived.path("version").asLong(), Map.of("setup", Map.of("name", "X")), 422)))
                .isEqualTo("ARCHIVED");
        call(as(manager, put(BASE + "/" + id + "/archived"), Map.of("archived", false)), 200);

        call(delete(BASE + "/" + id).header("Authorization", manager), 204);
        call(get(BASE + "/" + id).header("Authorization", manager), 404);
    }

    @Test
    void sendingAskesDeliveryAndFollowsItsProgress() throws Exception {
        JsonNode c =
                call(as(manager, post(BASE), Map.of("name", "Launch")), 201).path("data");
        String id = c.path("id").asText();
        assertThat(code(call(
                        as(
                                manager,
                                post(BASE + "/" + id + "/send"),
                                Map.of("version", c.path("version").asLong())),
                        422)))
                .isEqualTo("NOT_READY");
        UUID list = UUID.randomUUID();
        UUID sender = UUID.randomUUID();
        UUID content = UUID.randomUUID();
        JsonNode ready = update(
                        manager,
                        id,
                        c.path("version").asLong(),
                        Map.of(
                                "recipients",
                                Map.of("audience", Map.of("lists", List.of(list)), "estimate", 2, "summary", "1 list"),
                                "from",
                                Map.of("senderId", sender, "name", "Shop", "email", "news@shop.example"),
                                "subject",
                                Map.of("subject", "Hello"),
                                "content",
                                Map.of("contentId", content)),
                        200)
                .path("data");
        assertThat(ready.path("done").asInt()).isEqualTo(5);

        JsonNode sent = call(
                        as(
                                manager,
                                post(BASE + "/" + id + "/send"),
                                Map.of("version", ready.path("version").asLong())),
                        200)
                .path("data");
        assertThat(sent.path("status").asText()).isEqualTo("PROCESSING");
        assertThat(sent.path("sending").path("requestedAt").isNull()).isFalse();
        JsonNode event = json.readTree(jdbc.queryForObject(
                "select payload::text from campaign_outbox_event where event_type = ? and subject = ?",
                String.class,
                "campaign.campaign.send-requested.v1",
                "campaign/" + id));
        UUID sendId = UUID.fromString(event.path("sendId").asText());
        assertThat(event.path("contentId").asText()).isEqualTo(content.toString());
        assertThat(event.path("senderId").asText()).isEqualTo(sender.toString());
        assertThat(event.path("audience").path("lists").get(0).asText()).isEqualTo(list.toString());
        assertThat(event.path("subject").asText()).isEqualTo("Hello");
        assertThat(event.path("trackOpens").asBoolean()).isTrue();
        assertThat(event.path("trackClicks").asBoolean()).isTrue();
        // only drafts change; sent once
        assertThat(code(update(manager, id, sent.path("version").asLong(), Map.of("setup", Map.of("name", "X")), 422)))
                .isEqualTo("NOT_A_DRAFT");
        assertThat(code(call(
                        as(
                                manager,
                                post(BASE + "/" + id + "/send"),
                                Map.of("version", sent.path("version").asLong())),
                        422)))
                .isEqualTo("NOT_A_DRAFT");

        // delivery reports; progress of another send is ignored
        service.progress(new com.mailpilot.campaign.campaign.application.SendEvents.Progressed(
                UUID.randomUUID(), UUID.fromString(id), "SENT", 9, 9, 0, null));
        assertThat(call(get(BASE + "/" + id).header("Authorization", manager), 200)
                        .path("data")
                        .path("status")
                        .asText())
                .isEqualTo("PROCESSING");
        service.progress(new com.mailpilot.campaign.campaign.application.SendEvents.Progressed(
                sendId, UUID.fromString(id), "SENDING", 2, 1, 0, null));
        JsonNode sending =
                call(get(BASE + "/" + id).header("Authorization", manager), 200).path("data");
        assertThat(sending.path("status").asText()).isEqualTo("SENDING");
        assertThat(sending.path("sending").path("sent").asInt()).isEqualTo(1);
        assertThat(sending.path("sending").path("startedAt").isNull()).isFalse();
        service.progress(new com.mailpilot.campaign.campaign.application.SendEvents.Progressed(
                sendId, UUID.fromString(id), "SENT", 2, 2, 0, null));
        JsonNode done =
                call(get(BASE + "/" + id).header("Authorization", manager), 200).path("data");
        assertThat(done.path("status").asText()).isEqualTo("SENT");
        assertThat(done.path("sending").path("finishedAt").isNull()).isFalse();
        // the owner is told
        assertThat(jdbc.queryForObject(
                        "select count(*) from campaign_outbox_event where subject = 'notification/campaign.sent'",
                        Integer.class))
                .isEqualTo(1);
        // the delete of sent campaigns is refused
        assertThat(code(call(delete(BASE + "/" + id).header("Authorization", manager), 422)))
                .isEqualTo("NOT_A_DRAFT");

        // scheduled sends come later
        JsonNode s2 =
                call(as(manager, post(BASE), Map.of("name", "Later")), 201).path("data");
        JsonNode filled = update(
                        manager,
                        s2.path("id").asText(),
                        s2.path("version").asLong(),
                        Map.of(
                                "recipients",
                                Map.of("audience", Map.of("lists", List.of(list))),
                                "from",
                                Map.of("senderId", sender, "name", "Shop", "email", "news@shop.example"),
                                "subject",
                                Map.of("subject", "Hello"),
                                "content",
                                Map.of("contentId", content),
                                "sendTime",
                                Map.of(
                                        "mode", "SCHEDULED",
                                        "scheduledAt",
                                                Instant.now()
                                                        .plus(1, ChronoUnit.DAYS)
                                                        .toString(),
                                        "timeZone", "Asia/Kolkata")),
                        200)
                .path("data");
        assertThat(code(call(
                        as(
                                manager,
                                post(BASE + "/" + s2.path("id").asText() + "/send"),
                                Map.of("version", filled.path("version").asLong())),
                        422)))
                .isEqualTo("SCHEDULED_SEND");
    }

    @Test
    void scheduledCampaignsGoOutAtTheirTimeAndSendsCanBePausedOrCancelled() throws Exception {
        UUID list = UUID.randomUUID();
        Map<String, Object> sections = new HashMap<>();
        sections.put("recipients", Map.of("audience", Map.of("lists", List.of(list))));
        sections.put("from", Map.of("senderId", UUID.randomUUID(), "name", "Shop", "email", "news@shop.example"));
        sections.put("subject", Map.of("subject", "Hello"));
        sections.put("content", Map.of("contentId", UUID.randomUUID()));
        JsonNode c = call(as(manager, post(BASE), Map.of("name", "Later")), 201).path("data");
        String id = c.path("id").asText();
        JsonNode now =
                update(manager, id, c.path("version").asLong(), sections, 200).path("data");
        // send now is chosen: there is no time to schedule for
        assertThat(code(call(
                        as(
                                manager,
                                post(BASE + "/" + id + "/schedule"),
                                Map.of("version", now.path("version").asLong())),
                        422)))
                .isEqualTo("NO_TIME");
        Instant tomorrow = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        JsonNode timed = update(
                        manager,
                        id,
                        now.path("version").asLong(),
                        Map.of(
                                "sendTime",
                                Map.of(
                                        "mode",
                                        "SCHEDULED",
                                        "scheduledAt",
                                        tomorrow.toString(),
                                        "timeZone",
                                        "Asia/Kolkata")),
                        200)
                .path("data");
        assertThat(code(call(
                        as(
                                manager,
                                post(BASE + "/" + id + "/send"),
                                Map.of("version", timed.path("version").asLong())),
                        422)))
                .isEqualTo("SCHEDULED_SEND");
        JsonNode scheduled = call(
                        as(
                                manager,
                                post(BASE + "/" + id + "/schedule"),
                                Map.of("version", timed.path("version").asLong())),
                        200)
                .path("data");
        assertThat(scheduled.path("status").asText()).isEqualTo("SCHEDULED");
        assertThat(code(update(
                        manager, id, scheduled.path("version").asLong(), Map.of("setup", Map.of("name", "X")), 422)))
                .as("a scheduled campaign is not changed")
                .isEqualTo("NOT_A_DRAFT");

        // a new time; not too soon
        Instant later = tomorrow.plus(2, ChronoUnit.HOURS);
        assertThat(code(call(
                        as(
                                manager,
                                put(BASE + "/" + id + "/schedule"),
                                Map.of(
                                        "version", scheduled.path("version").asLong(),
                                        "scheduledAt",
                                                Instant.now().plusSeconds(30).toString(),
                                        "timeZone", "Asia/Kolkata")),
                        422)))
                .isEqualTo("TIME_TOO_SOON");
        JsonNode moved = call(
                        as(
                                manager,
                                put(BASE + "/" + id + "/schedule"),
                                Map.of(
                                        "version", scheduled.path("version").asLong(),
                                        "scheduledAt", later.toString(),
                                        "timeZone", "Europe/London")),
                        200)
                .path("data");
        assertThat(Instant.parse(moved.path("scheduledAt").asText())).isEqualTo(later);
        assertThat(moved.path("timeZone").asText()).isEqualTo("Europe/London");

        // off the schedule and on again
        JsonNode draft = call(
                        delete(BASE + "/" + id + "/schedule?version="
                                        + moved.path("version").asLong())
                                .header("Authorization", manager),
                        200)
                .path("data");
        assertThat(draft.path("status").asText()).isEqualTo("DRAFT");
        JsonNode again = call(
                        as(
                                manager,
                                post(BASE + "/" + id + "/schedule"),
                                Map.of("version", draft.path("version").asLong())),
                        200)
                .path("data");

        // not due yet: nothing goes; due: it is sent like Send
        assertThat(service.dispatchDue()).isZero();
        jdbc.update("update campaign set scheduled_at = now() - interval '1 minute' where id = cast(? as uuid)", id);
        assertThat(service.dispatchDue()).isEqualTo(1);
        JsonNode going =
                call(get(BASE + "/" + id).header("Authorization", manager), 200).path("data");
        assertThat(going.path("status").asText()).isEqualTo("PROCESSING");
        assertThat(jdbc.queryForObject(
                        "select count(*) from campaign_outbox_event where event_type = 'campaign.campaign.send-requested.v1'"
                                + " and subject = ?",
                        Integer.class,
                        "campaign/" + id))
                .isEqualTo(1);
        assertThat(service.dispatchDue()).as("once").isZero();
        UUID sendId = UUID.fromString(
                jdbc.queryForObject("select send_id::text from campaign where id = cast(? as uuid)", String.class, id));

        // pause, resume, cancel: each asks delivery
        assertThat(code(call(as(manager, post(BASE + "/" + id + "/resume"), Map.of()), 422)))
                .isEqualTo("NOT_POSSIBLE");
        assertThat(call(as(manager, post(BASE + "/" + id + "/pause"), Map.of()), 200)
                        .path("data")
                        .path("status")
                        .asText())
                .isEqualTo("PAUSED");
        // a report from before the pause took effect does not undo it
        service.progress(new com.mailpilot.campaign.campaign.application.SendEvents.Progressed(
                sendId, UUID.fromString(id), "SENDING", 3, 1, 0, null));
        assertThat(call(get(BASE + "/" + id).header("Authorization", manager), 200)
                        .path("data")
                        .path("status")
                        .asText())
                .isEqualTo("PAUSED");
        assertThat(call(as(manager, post(BASE + "/" + id + "/resume"), Map.of()), 200)
                        .path("data")
                        .path("status")
                        .asText())
                .isEqualTo("SENDING");
        assertThat(call(as(manager, post(BASE + "/" + id + "/cancel"), Map.of()), 200)
                        .path("data")
                        .path("status")
                        .asText())
                .isEqualTo("CANCELLED");
        service.progress(new com.mailpilot.campaign.campaign.application.SendEvents.Progressed(
                sendId, UUID.fromString(id), "SENDING", 3, 1, 0, null));
        JsonNode cancelled =
                call(get(BASE + "/" + id).header("Authorization", manager), 200).path("data");
        assertThat(cancelled.path("status").asText()).isEqualTo("CANCELLED");
        List<String> actions = new java.util.ArrayList<>();
        for (String p : jdbc.queryForList(
                "select payload::text from campaign_outbox_event where event_type = 'campaign.campaign.send-control.v1'"
                        + " and subject = ? order by occurred_at, id",
                String.class,
                "campaign/" + id)) {
            JsonNode n = json.readTree(p);
            assertThat(n.path("sendId").asText()).isEqualTo(sendId.toString());
            actions.add(n.path("action").asText());
        }
        assertThat(actions).containsExactly("PAUSE", "RESUME", "CANCEL");
        assertThat(code(call(as(manager, post(BASE + "/" + id + "/cancel"), Map.of()), 422)))
                .isEqualTo("NOT_POSSIBLE");
    }

    @Test
    void overviewCountsCampaignsByStatusAndListsWhatIsNext() throws Exception {
        UUID mine = UUID.randomUUID();
        String own = TestJwt.user()
                .user(mine)
                .perms(ALL)
                .scopes("campaign.campaign.view@OWN")
                .bearer();
        String[] ids = new String[5];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = call(as(own, post(BASE), Map.of("name", "Overview " + i)), 201)
                    .path("data")
                    .path("id")
                    .asText();
        }
        String theirs = call(as(manager, post(BASE), Map.of("name", "Not mine")), 201)
                .path("data")
                .path("id")
                .asText();
        jdbc.update(
                "update campaign set status = 'SCHEDULED', send_mode = 'SCHEDULED', scheduled_at = now() + interval '2 days'"
                        + " where id = cast(? as uuid)",
                ids[0]);
        jdbc.update(
                "update campaign set status = 'SCHEDULED', send_mode = 'SCHEDULED', scheduled_at = now() + interval '1 day'"
                        + " where id = cast(? as uuid)",
                ids[1]);
        jdbc.update("update campaign set status = 'FAILED' where id = cast(? as uuid)", ids[2]);
        jdbc.update(
                "update campaign set status = 'SENT', sent_at = now(), updated_at = now() where id = cast(? as uuid)",
                ids[3]);
        jdbc.update("update campaign set archived_at = now() where id = cast(? as uuid)", ids[4]);

        JsonNode o =
                call(get(BASE + "/overview").header("Authorization", own), 200).path("data");
        assertThat(o.path("total").asLong()).as("archived left out").isEqualTo(4);
        assertThat(o.path("byStatus").path("SCHEDULED").asLong()).isEqualTo(2);
        assertThat(o.path("byStatus").path("FAILED").asLong()).isEqualTo(1);
        assertThat(o.path("byStatus").path("SENT").asLong()).isEqualTo(1);
        assertThat(o.path("byStatus").path("DRAFT").asLong()).isZero();
        assertThat(o.path("scheduled").findValuesAsText("id"))
                .as("soonest first")
                .containsExactly(ids[1], ids[0]);
        assertThat(o.path("failed").findValuesAsText("id")).containsExactly(ids[2]);
        assertThat(o.path("recent").findValuesAsText("id")).containsExactly(ids[3]);
        assertThat(o.path("drafts")).isEmpty();

        JsonNode all = call(get(BASE + "/overview").header("Authorization", manager), 200)
                .path("data");
        assertThat(all.path("drafts").findValuesAsText("id")).contains(theirs);
        assertThat(all.path("total").asLong()).isGreaterThanOrEqualTo(5);
        call(
                get(BASE + "/overview")
                        .header(
                                "Authorization",
                                TestJwt.user().perms("campaign.campaign.create").bearer()),
                403);
    }

    @Test
    void ownScopeAndPermissions() throws Exception {
        UUID mine = UUID.randomUUID();
        String own = TestJwt.user()
                .user(mine)
                .perms(ALL)
                .scopes("campaign.campaign.view@OWN", "campaign.campaign.update@OWN", "campaign.campaign.delete@OWN")
                .bearer();
        String theirs = call(as(manager, post(BASE), Map.of("name", "Theirs")), 201)
                .path("data")
                .path("id")
                .asText();
        String ours = call(as(own, post(BASE), Map.of("name", "Ours")), 201)
                .path("data")
                .path("id")
                .asText();
        JsonNode seen =
                call(get(BASE + "?size=100").header("Authorization", own), 200).path("data");
        assertThat(seen.findValuesAsText("id")).contains(ours).doesNotContain(theirs);
        call(get(BASE + "/" + theirs).header("Authorization", own), 404);
        call(delete(BASE + "/" + theirs).header("Authorization", own), 404);
        call(get(BASE + "/" + ours).header("Authorization", own), 200);

        String viewer = TestJwt.user().perms("campaign.campaign.view").bearer();
        call(get(BASE + "/" + theirs).header("Authorization", viewer), 200);
        call(as(viewer, post(BASE), Map.of("name", "x")), 403);
        call(as(viewer, put(BASE + "/" + theirs), Map.of("version", 0)), 403);
        call(get(BASE), 401);
    }
}
