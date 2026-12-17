package com.mailpilot.audience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.audience.bulk.application.BulkRunner;
import com.mailpilot.common.test.security.TestJwt;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Bulk actions: chosen contacts changed at once (status, tags, a field, owner, delete and restore,
 * lists and groups), every contact a filter finds in the background with a notification, the checks,
 * one action at a time, cancelling, scope, and one audit event per action.
 */
class BulkIntegrationTest extends AudienceIntegrationTest {

    private static final String BULK = "/api/v1/audience/contacts/bulk";
    private static final String CONTACTS = "/api/v1/audience/contacts";

    @Autowired
    private BulkRunner runner;

    private JsonNode bulk(String token, String query, Map<String, Object> body, int status) throws Exception {
        MockHttpServletRequestBuilder r = post(BULK + (query == null ? "" : "?" + query));
        return call(withJson(r.header("Authorization", token), body), status);
    }

    private static Map<String, Object> action(String action, Map<String, Object> params, List<String> ids) {
        Map<String, Object> m = new HashMap<>();
        m.put("action", action);
        m.put("params", params);
        if (ids != null) {
            m.put("contactIds", ids);
        }
        return m;
    }

    private String contact(String token, Map<String, Object> attrs) throws Exception {
        return call(withJson(post(CONTACTS).header("Authorization", token), newContact(attrs)), 201)
                .path("data")
                .path("id")
                .asText();
    }

    private JsonNode contactById(String id) throws Exception {
        return call(get(CONTACTS + "/" + id).header("Authorization", token()), 200)
                .path("data");
    }

    private String tag(String name) throws Exception {
        return call(
                        withJson(
                                post("/api/v1/audience/tags").header("Authorization", token()),
                                Map.of("name", name, "color", "blue")),
                        201)
                .path("data")
                .path("id")
                .asText();
    }

    private String list(String name) throws Exception {
        return call(
                        withJson(post("/api/v1/audience/lists").header("Authorization", token()), Map.of("name", name)),
                        201)
                .path("data")
                .path("id")
                .asText();
    }

    private long outbox(String subject, String entityId) {
        return jdbc.queryForObject(
                "select count(*) from audience_outbox_event where (event_type = ? or subject = ?)"
                        + " and payload->>'entityId' = ?",
                Long.class,
                subject,
                subject,
                entityId);
    }

    private static String code(JsonNode error) {
        return error.path("error").path("code").asText();
    }

    @Test
    void changesChosenContactsAtOnce() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            ids.add(contact(token(), Map.of("email", email("b" + i), "company", "Old " + run)));
        }
        String vip = tag("vip-" + run);

        JsonNode tagged = bulk(token(), null, action("ADD_TAGS", Map.of("tagIds", List.of(vip)), ids), 201)
                .path("data");
        assertThat(tagged.path("status").asText()).isEqualTo("DONE");
        assertThat(tagged.path("changed").asInt()).isEqualTo(3);
        assertThat(tagged.path("description").asText()).isEqualTo("Add tag vip-" + run);
        assertThat(tagged.path("selection").asText()).isEqualTo("3 chosen contacts");
        assertThat(contactById(ids.get(0)).path("tags").path(0).path("name").asText())
                .isEqualTo("vip-" + run);
        JsonNode again = bulk(token(), null, action("ADD_TAGS", Map.of("tagIds", List.of(vip)), ids), 201)
                .path("data");
        assertThat(again.path("skipped").asInt()).as("they have it already").isEqualTo(3);
        bulk(token(), null, action("REMOVE_TAGS", Map.of("tagIds", List.of(vip)), ids.subList(0, 1)), 201);
        assertThat(contactById(ids.get(0)).path("tags")).isEmpty();

        JsonNode unsub = bulk(
                        token(),
                        null,
                        action("STATUS", Map.of("status", "UNSUBSCRIBED", "reason", "Asked by phone"), ids),
                        201)
                .path("data");
        assertThat(unsub.path("changed").asInt()).isEqualTo(3);
        assertThat(contactById(ids.get(1)).path("status").asText()).isEqualTo("UNSUBSCRIBED");
        JsonNode history =
                call(get(CONTACTS + "/" + ids.get(1) + "/status-history").header("Authorization", token()), 200);
        assertThat(history.path("data").path(0).path("reason").asText()).isEqualTo("Asked by phone");
        JsonNode noConsent =
                bulk(token(), null, action("STATUS", Map.of("status", "SUBSCRIBED", "reason", "x"), ids), 422);
        assertThat(code(noConsent)).isEqualTo("CONSENT_REQUIRED");

        bulk(token(), null, action("SET_FIELD", Map.of("field", "jobTitle", "value", "Buyer"), ids), 201);
        assertThat(contactById(ids.get(2)).path("jobTitle").asText()).isEqualTo("Buyer");
        Map<String, Object> clearName = new HashMap<>();
        clearName.put("field", "firstName");
        clearName.put("value", null);
        assertThat(code(bulk(token(), null, action("SET_FIELD", clearName, ids), 422)))
                .isEqualTo("FIELD_REQUIRED");
        assertThat(code(bulk(token(), null, action("SET_FIELD", Map.of("field", "email", "value", "x"), ids), 422)))
                .isEqualTo("UNKNOWN_FIELD");
        assertThat(code(bulk(token(), null, action("SET_FIELD", Map.of("field", "country", "value", "ZZ"), ids), 422)))
                .isEqualTo("INVALID_COUNTRY");

        JsonNode activity = call(get(CONTACTS + "/" + ids.get(2) + "/activity").header("Authorization", token()), 200);
        List<String> types = new ArrayList<>();
        activity.path("data")
                .path("items")
                .forEach(a -> types.add(a.path("type").asText()));
        assertThat(types).contains("TAGGED", "STATUS_CHANGED", "UPDATED");
        assertThat(outbox("audit.entity.changed.v1", tagged.path("id").asText()))
                .as("one audit event for the action")
                .isEqualTo(1);
    }

    @Test
    void changesListsOwnersAndDeletesAndRestores() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            ids.add(contact(token(), Map.of("email", email("l" + i))));
        }
        String leads = list("Leads " + run);
        String won = list("Won " + run);
        JsonNode added = bulk(token(), null, action("ADD_TO_LIST", Map.of("listId", leads), ids), 201)
                .path("data");
        assertThat(added.path("changed").asInt()).isEqualTo(2);
        JsonNode moved = bulk(
                        token(),
                        "filter=listId:eq:" + leads,
                        action("MOVE_TO_LIST", Map.of("fromListId", leads, "toListId", won), null),
                        201)
                .path("data");
        assertThat(moved.path("changed").asInt()).isEqualTo(2);
        assertThat(moved.path("selection").asText()).isEqualTo("List: Leads " + run);
        assertThat(contactById(ids.get(0)).path("lists").path(0).path("name").asText())
                .isEqualTo("Won " + run);
        assertThat(code(bulk(
                        token(), null, action("MOVE_TO_LIST", Map.of("fromListId", won, "toListId", won), ids), 422)))
                .isEqualTo("SAME_LIST");

        UUID newOwner = UUID.randomUUID();
        bulk(
                token(),
                null,
                action("OWNER", Map.of("ownerId", newOwner.toString(), "ownerName", "Omar Owner"), ids),
                201);
        assertThat(contactById(ids.get(0)).path("ownerName").asText()).isEqualTo("Omar Owner");
        String noAssign = TestJwt.user()
                .perms("audience.contact.view", "audience.contact.bulk_update")
                .bearer();
        bulk(noAssign, null, action("OWNER", Map.of("ownerId", newOwner.toString(), "ownerName", "X"), ids), 403);
        bulk(noAssign, null, action("DELETE", Map.of(), ids), 403);
        String noBulk = TestJwt.user()
                .perms("audience.contact.view", "audience.contact.delete")
                .bearer();
        bulk(noBulk, null, action("DELETE", Map.of(), ids), 403);

        JsonNode deleted =
                bulk(token(), null, action("DELETE", Map.of(), ids), 201).path("data");
        assertThat(deleted.path("changed").asInt()).isEqualTo(2);
        call(get(CONTACTS + "/" + ids.get(0)).header("Authorization", token()), 404);
        JsonNode restored = call(
                        withJson(
                                post(CONTACTS + "/deleted/restore").header("Authorization", token()),
                                Map.of("contactIds", ids)),
                        200)
                .path("data");
        assertThat(restored.path("restored").asInt()).isEqualTo(2);
        assertThat(contactById(ids.get(1)).path("email").asText()).startsWith("l1-");
    }

    @Test
    void largeActionsRunInTheBackgroundOneAtATime() throws Exception {
        String run = "bulkrun" + UUID.randomUUID().toString().substring(0, 6);
        UUID me = manager.userId();
        Instant now = Instant.now();
        jdbc.batchUpdate(
                "insert into contact (id, email, first_name, company, status, status_changed_at, source, custom,"
                        + " owner_name, created_at, created_by, updated_at, updated_by, version)"
                        + " values (?, ?, 'Pat', ?, 'SUBSCRIBED', ?, 'API', '{}'::jsonb, 'Mia Manager', ?, ?, ?, ?, 0)",
                java.util.stream.IntStream.range(0, 1005).boxed().toList(),
                500,
                (ps, i) -> {
                    ps.setObject(1, UUID.randomUUID());
                    ps.setString(2, run + "-" + i + "@example.com");
                    ps.setString(3, run);
                    ps.setTimestamp(4, Timestamp.from(now));
                    ps.setTimestamp(5, Timestamp.from(now));
                    ps.setObject(6, me);
                    ps.setTimestamp(7, Timestamp.from(now));
                    ps.setObject(8, me);
                });

        JsonNode queued = bulk(
                        token(), "q=" + run, action("SET_FIELD", Map.of("field", "city", "value", "Pune"), null), 201)
                .path("data");
        assertThat(queued.path("status").asText()).isEqualTo("QUEUED");
        assertThat(queued.path("total").asInt()).isEqualTo(1005);
        assertThat(code(bulk(token(), "q=" + run, action("DELETE", Map.of(), null), 409)))
                .as("one action at a time")
                .isEqualTo("BULK_ACTION_RUNNING");

        while (runner.runNext()) {
            // every waiting action, this one included
        }
        String id = queued.path("id").asText();
        JsonNode done =
                call(get(BULK + "/" + id).header("Authorization", token()), 200).path("data");
        assertThat(done.path("status").asText()).isEqualTo("DONE");
        assertThat(done.path("changed").asInt()).isEqualTo(1005);
        assertThat(done.path("processed").asInt()).isEqualTo(1005);
        assertThat(jdbc.queryForObject(
                        "select count(*) from contact where company = ? and city = 'Pune'", Long.class, run))
                .isEqualTo(1005);
        assertThat(jdbc.queryForObject(
                        "select count(*) from contact_bulk_target where bulk_id = cast(? as uuid)", Long.class, id))
                .as("the fixed contacts are removed at the end")
                .isZero();
        assertThat(jdbc.queryForObject(
                        "select count(*) from audience_outbox_event where subject = ? and payload->>'link' = ?",
                        Long.class,
                        "notification/" + BulkRunner.FINISHED,
                        "/contacts/bulk?action=" + id))
                .isEqualTo(1);

        JsonNode stopping =
                bulk(token(), "q=" + run, action("DELETE", Map.of(), null), 201).path("data");
        call(post(BULK + "/" + stopping.path("id").asText() + "/cancel").header("Authorization", token()), 200);
        while (runner.runNext()) {
            // the cancelled action stops before its first batch
        }
        JsonNode cancelled = call(get(BULK + "/" + stopping.path("id").asText()).header("Authorization", token()), 200)
                .path("data");
        assertThat(cancelled.path("status").asText()).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject(
                        "select count(*) from contact where company = ? and deleted_at is null", Long.class, run))
                .isEqualTo(1005);
        JsonNode history = call(get(BULK).header("Authorization", token()), 200);
        assertThat(history.path("data").size()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void ownScopeChangesOnlyOwnContacts() throws Exception {
        String theirs = contact(token(), Map.of("email", email("theirs")));
        TestJwt.Builder own = TestJwt.user()
                .perms("audience.contact.view", "audience.contact.create", "audience.contact.bulk_update")
                .scopes("audience.contact.view@OWN", "audience.contact.create@OWN", "audience.contact.bulk_update@OWN");
        String mine = contact(own.bearer(), Map.of("email", email("mine")));
        JsonNode r = bulk(
                        own.bearer(),
                        null,
                        action("SET_FIELD", Map.of("field", "company", "value", "Mine Ltd"), List.of(mine, theirs)),
                        201)
                .path("data");
        assertThat(r.path("total").asInt())
                .as("the other person's contact is not selected")
                .isEqualTo(1);
        assertThat(r.path("changed").asInt()).isEqualTo(1);
        assertThat(contactById(theirs).path("company").isNull()).isTrue();
        call(get(BULK + "/" + r.path("id").asText()).header("Authorization", own.bearer()), 200);
        JsonNode other = bulk(token(), null, action("DELETE", Map.of(), List.of(theirs)), 201)
                .path("data");
        call(get(BULK + "/" + other.path("id").asText()).header("Authorization", own.bearer()), 404);
    }
}
