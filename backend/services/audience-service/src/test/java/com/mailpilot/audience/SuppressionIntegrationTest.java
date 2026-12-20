package com.mailpilot.audience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.audience.suppression.application.SuppressionImportRunner;
import com.mailpilot.common.test.security.TestJwt;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;

/**
 * The suppression list: adding and lifting addresses with contact status kept in step, new and restored
 * contacts with a suppressed address, suppressing from a contact and in bulk, the recipient count, file
 * imports, history, export and permissions.
 */
class SuppressionIntegrationTest extends AudienceIntegrationTest {

    private static final String BASE = "/api/v1/audience";
    private static final String SUPPRESSIONS = BASE + "/suppressions";

    @Autowired
    private SuppressionImportRunner runner;

    private String contact(String address) throws Exception {
        return call(
                        withJson(
                                post(BASE + "/contacts").header("Authorization", token()),
                                newContact(Map.of("email", address))),
                        201)
                .path("data")
                .path("id")
                .asText();
    }

    private JsonNode contactById(String id) throws Exception {
        return call(get(BASE + "/contacts/" + id).header("Authorization", token()), 200)
                .path("data");
    }

    private JsonNode add(String token, List<String> emails, String reason, int status) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("emails", emails);
        body.put("reason", reason);
        body.put("note", "test");
        return call(withJson(post(SUPPRESSIONS).header("Authorization", token), body), status);
    }

    private JsonNode lift(List<String> emails, String reason, int status) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("emails", emails);
        body.put("reason", reason);
        return call(withJson(post(SUPPRESSIONS + "/lift").header("Authorization", token()), body), status);
    }

    private static String code(JsonNode error) {
        return error.path("error").path("code").asText();
    }

    @Test
    void keepsContactStatusInStepWhenAddingAndLifting() throws Exception {
        String bounced = email("bounce");
        String plain = email("plain");
        String bouncedId = contact(bounced);
        String plainId = contact(plain.toUpperCase());

        JsonNode added = add(token(), List.of(bounced, "not an address"), "HARD_BOUNCE", 200)
                .path("data");
        assertThat(added.path("added").asInt()).isEqualTo(1);
        assertThat(added.path("invalid").path(0).asText()).isEqualTo("not an address");
        assertThat(added.path("contactsChanged").asInt()).isEqualTo(1);
        assertThat(contactById(bouncedId).path("status").asText()).isEqualTo("BOUNCED");
        JsonNode history =
                call(get(BASE + "/contacts/" + bouncedId + "/status-history").header("Authorization", token()), 200);
        assertThat(history.path("data").path(0).path("reason").asText())
                .isEqualTo("On the suppression list: Hard bounce");

        JsonNode again = add(token(), List.of(bounced.toUpperCase(), plain), "MANUAL", 200)
                .path("data");
        assertThat(again.path("already").asInt()).isEqualTo(1);
        assertThat(again.path("added").asInt()).isEqualTo(1);
        assertThat(contactById(plainId).path("status").asText())
                .as("the address matches whatever its case")
                .isEqualTo("SUPPRESSED");
        call(
                withJson(
                        post(BASE + "/contacts/" + plainId + "/status").header("Authorization", token()),
                        Map.of("status", "SUBSCRIBED", "reason", "x", "consent", true)),
                422);

        JsonNode list = call(
                get(SUPPRESSIONS + "?q=" + bounced.substring(0, 12) + "&filter=reason:eq:HARD_BOUNCE")
                        .header("Authorization", token()),
                200);
        assertThat(list.path("data").path(0).path("email").asText()).isEqualTo(bounced);
        assertThat(list.path("data").path(0).path("source").asText()).isEqualTo("MANUAL");

        assertThat(code(lift(List.of(bounced), " ", 422))).isEqualTo("REASON_REQUIRED");
        JsonNode lifted = lift(List.of(bounced, "nobody@example.com"), "Fixed mailbox", 200)
                .path("data");
        assertThat(lifted.path("lifted").asInt()).isEqualTo(1);
        assertThat(lifted.path("notOnList").asInt()).isEqualTo(1);
        assertThat(contactById(bouncedId).path("status").asText())
                .as("never straight back to subscribed")
                .isEqualTo("UNSUBSCRIBED");
        JsonNode events =
                call(get(SUPPRESSIONS + "/history").param("email", bounced).header("Authorization", token()), 200);
        List<String> actions = new ArrayList<>();
        events.path("data").forEach(e -> actions.add(e.path("action").asText()));
        assertThat(actions).containsExactly("LIFTED", "ADDED");
        assertThat(events.path("data").path(0).path("note").asText()).isEqualTo("Fixed mailbox");
    }

    @Autowired
    private com.mailpilot.audience.contact.application.BounceSuppressions bounces;

    @Test
    void bouncesAndComplaintsFromDeliveryAreSuppressed() throws Exception {
        String hard = email("hard");
        String spam = email("spam");
        String hardId = contact(hard);
        String spamId = contact(spam);

        bounces.suppress(new com.mailpilot.audience.contact.application.BounceSuppressions.SuppressRequested(
                hard.toUpperCase(), "HARD_BOUNCE", "Hard bounce (5.1.1)", java.util.UUID.randomUUID()));
        bounces.suppress(new com.mailpilot.audience.contact.application.BounceSuppressions.SuppressRequested(
                spam, "COMPLAINT", "Marked a campaign email as spam", java.util.UUID.randomUUID()));
        // the same again, and an address that is not one: nothing changes
        bounces.suppress(new com.mailpilot.audience.contact.application.BounceSuppressions.SuppressRequested(
                spam, "HARD_BOUNCE", "later bounce", java.util.UUID.randomUUID()));
        bounces.suppress(new com.mailpilot.audience.contact.application.BounceSuppressions.SuppressRequested(
                "not an address", "HARD_BOUNCE", null, java.util.UUID.randomUUID()));

        assertThat(contactById(hardId).path("status").asText()).isEqualTo("BOUNCED");
        assertThat(contactById(spamId).path("status").asText()).isEqualTo("COMPLAINED");
        JsonNode h = call(get(SUPPRESSIONS + "?q=" + hard).header("Authorization", token()), 200)
                .path("data")
                .path(0);
        assertThat(h.path("reason").asText()).isEqualTo("HARD_BOUNCE");
        assertThat(h.path("source").asText()).isEqualTo("BOUNCE");
        assertThat(h.path("note").asText()).isEqualTo("Hard bounce (5.1.1)");
        JsonNode c = call(get(SUPPRESSIONS + "?q=" + spam).header("Authorization", token()), 200)
                .path("data")
                .path(0);
        assertThat(c.path("reason").asText()).as("the first reason is kept").isEqualTo("COMPLAINT");
        assertThat(c.path("source").asText()).isEqualTo("COMPLAINT");
    }

    @Autowired
    private com.mailpilot.audience.contact.application.EmailEngagement engagement;

    @Test
    void opensAndClicksFromDeliveryGoOnTheContactsTimeline() throws Exception {
        String id = contact(email("reader"));
        java.util.UUID campaign = java.util.UUID.randomUUID();
        // after the contact was made, so newest first is click, open, then made
        java.time.Instant at = java.time.Instant.now().plusSeconds(60);
        engagement.record(new com.mailpilot.audience.contact.application.EmailEngagement.Engaged(
                java.util.UUID.fromString(id),
                campaign,
                "Spring sale",
                java.util.UUID.randomUUID(),
                "OPEN",
                null,
                "Mobile",
                "IN",
                at,
                null));
        engagement.record(new com.mailpilot.audience.contact.application.EmailEngagement.Engaged(
                java.util.UUID.fromString(id),
                campaign,
                "Spring sale",
                java.util.UUID.randomUUID(),
                "CLICK",
                "https://shop.example/sale",
                "Unknown",
                null,
                at.plusSeconds(30),
                null));
        // a contact that is gone: nothing
        engagement.record(new com.mailpilot.audience.contact.application.EmailEngagement.Engaged(
                java.util.UUID.randomUUID(),
                campaign,
                "Spring sale",
                java.util.UUID.randomUUID(),
                "OPEN",
                null,
                null,
                null,
                at,
                null));

        JsonNode items = call(get(BASE + "/contacts/" + id + "/activity").header("Authorization", token()), 200)
                .path("data")
                .path("items");
        JsonNode click = items.get(0);
        assertThat(click.path("type").asText()).isEqualTo("EMAIL_CLICKED");
        assertThat(click.path("details").path("url").asText()).isEqualTo("https://shop.example/sale");
        assertThat(click.path("details").path("campaignName").asText()).isEqualTo("Spring sale");
        assertThat(click.path("details").has("device"))
                .as("Unknown is left out")
                .isFalse();
        JsonNode open = items.get(1);
        assertThat(open.path("type").asText()).isEqualTo("EMAIL_OPENED");
        assertThat(open.path("details").path("device").asText()).isEqualTo("Mobile");
        assertThat(open.path("details").path("country").asText()).isEqualTo("IN");
        assertThat(open.path("actorName").asText()).isEqualTo("MailPilot");
    }

    @Test
    void newRestoredSuppressedAndBulkContactsFollowTheList() throws Exception {
        String address = email("later");
        add(token(), List.of(address), "COMPLAINT", 200);
        String id = contact(address);
        assertThat(contactById(id).path("status").asText())
                .as("a new contact with a suppressed address")
                .isEqualTo("COMPLAINED");

        String other = email("restored");
        String otherId = contact(other);
        call(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
                                BASE + "/contacts/" + otherId)
                        .header("Authorization", token()),
                204);
        add(token(), List.of(other), "INVALID", 200);
        call(post(BASE + "/contacts/" + otherId + "/restore").header("Authorization", token()), 200);
        assertThat(contactById(otherId).path("status").asText()).isEqualTo("SUPPRESSED");

        String single = contact(email("single"));
        JsonNode one = call(
                        withJson(
                                post(SUPPRESSIONS + "/contacts/" + single).header("Authorization", token()),
                                Map.of("reason", "MANUAL", "note", "Asked us by phone")),
                        200)
                .path("data");
        assertThat(one.path("added").asInt()).isEqualTo(1);
        assertThat(contactById(single).path("status").asText()).isEqualTo("SUPPRESSED");

        List<String> ids = List.of(contact(email("bulk1")), contact(email("bulk2")));
        Map<String, Object> bulk = new HashMap<>();
        bulk.put("action", "SUPPRESS");
        bulk.put("params", Map.of("reason", "MANUAL", "note", "Old list"));
        bulk.put("contactIds", ids);
        JsonNode done = call(withJson(post(BASE + "/contacts/bulk").header("Authorization", token()), bulk), 201)
                .path("data");
        assertThat(done.path("changed").asInt()).isEqualTo(2);
        assertThat(done.path("description").asText()).isEqualTo("Suppress (Manual): Old list");
        assertThat(contactById(ids.get(1)).path("status").asText()).isEqualTo("SUPPRESSED");
        String noSuppress = TestJwt.user()
                .perms("audience.contact.view", "audience.contact.bulk_update")
                .bearer();
        call(withJson(post(BASE + "/contacts/bulk").header("Authorization", noSuppress), bulk), 403);
    }

    @Test
    void recipientCountSkipsSuppressedAddressesEvenWhenStatusLags() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        String a = contact(email("ra"));
        String b = contact(email("rb"));
        String list = call(
                        withJson(post(BASE + "/lists").header("Authorization", token()), Map.of("name", "S " + run)),
                        201)
                .path("data")
                .path("id")
                .asText();
        call(
                withJson(
                        post(BASE + "/lists/" + list + "/contacts").header("Authorization", token()),
                        Map.of("contactIds", List.of(a, b))),
                200);
        String bEmail = contactById(b).path("email").asText();
        jdbc.update(
                "insert into suppression (email, reason, source, created_at, created_by, created_by_name)"
                        + " values (lower(?), 'MANUAL', 'API', now(), ?, 'Test')",
                bEmail,
                UUID.randomUUID());
        Map<String, Object> selection = Map.of("lists", List.of(list));
        JsonNode c = call(withJson(post(BASE + "/recipients/count").header("Authorization", token()), selection), 200)
                .path("data");
        assertThat(c.path("eligible").asLong()).isEqualTo(1);
        assertThat(c.path("notSubscribed").path("SUPPRESSED").asLong()).isEqualTo(1);
        JsonNode preview =
                call(withJson(post(BASE + "/recipients/preview").header("Authorization", token()), selection), 200);
        assertThat(preview.path("data").size()).isEqualTo(1);
        assertThat(preview.path("data").path(0).path("id").asText()).isEqualTo(a);
    }

    @Test
    void importsFilesExportsAndChecksPermissions() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        String known = email("file");
        String knownId = contact(known);
        String csv = "Name;E-mail;Reason\nKnown;" + known + ";spam complaint\nNo;not-an-address;\nNew;new-" + run
                + "@example.com;\n";
        JsonNode done = call(
                        multipart(SUPPRESSIONS + "/imports")
                                .file(new MockMultipartFile(
                                        "file", "block.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8)))
                                .param("reason", "MANUAL")
                                .header("Authorization", token()),
                        201)
                .path("data");
        assertThat(done.path("status").asText())
                .as("small files are read at once")
                .isEqualTo("DONE");
        assertThat(done.path("rowsRead").asInt()).isEqualTo(3);
        assertThat(done.path("added").asInt()).isEqualTo(2);
        assertThat(done.path("invalid").asInt()).isEqualTo(1);
        assertThat(done.path("invalidSample").path(0).path("row").asInt()).isEqualTo(3);
        assertThat(contactById(knownId).path("status").asText())
                .as("the Reason column wins over the file's reason")
                .isEqualTo("COMPLAINED");

        String noTitles = "first-" + run + "@example.com\nsecond-" + run + "@example.com\n";
        JsonNode bare = call(
                        multipart(SUPPRESSIONS + "/imports")
                                .file(new MockMultipartFile(
                                        "file", "plain.csv", "text/csv", noTitles.getBytes(StandardCharsets.UTF_8)))
                                .header("Authorization", token()),
                        201)
                .path("data");
        assertThat(bare.path("added").asInt())
                .as("no titles: the first row is an address too")
                .isEqualTo(2);

        JsonNode refused = call(
                multipart(SUPPRESSIONS + "/imports")
                        .file(new MockMultipartFile(
                                "file", "x.csv", "text/csv", "Name\nPat\n".getBytes(StandardCharsets.UTF_8)))
                        .header("Authorization", token()),
                422);
        assertThat(code(refused)).isEqualTo("NO_EMAIL_COLUMN");

        String exported = mvc.perform(get(SUPPRESSIONS + "/export?q=" + run).header("Authorization", token()))
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(exported).startsWith("﻿Email,Reason");
        assertThat(exported).contains("new-" + run + "@example.com", "first-" + run + "@example.com");
        assertThat(runner.runNext()).as("nothing left waiting").isFalse();

        String viewer = TestJwt.user().perms("deliverability.suppression.view").bearer();
        call(get(SUPPRESSIONS).header("Authorization", viewer), 200);
        add(viewer, List.of(email("x")), "MANUAL", 403);
        call(get(SUPPRESSIONS + "/export").header("Authorization", viewer), 403);
        call(get(SUPPRESSIONS + "/imports").header("Authorization", viewer), 403);
    }
}
