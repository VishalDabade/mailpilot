package com.mailpilot.audience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.audience.contact.application.ContactService;
import com.mailpilot.common.test.security.TestJwt;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Contacts: add, read, change, status rules, search and filters, own-records scope, delete and restore. */
class ContactIntegrationTest extends AudienceIntegrationTest {

    private static final String CONTACTS = "/api/v1/audience/contacts";

    @Autowired
    private ContactService service;

    private JsonNode create(String token, Map<String, Object> body, int status) throws Exception {
        return call(withJson(post(CONTACTS).header("Authorization", token), body), status);
    }

    private String createContact(Map<String, Object> contact) throws Exception {
        return create(token(), newContact(contact), 201).path("data").path("id").asText();
    }

    private JsonNode list(String token, String query) throws Exception {
        return call(get(CONTACTS + "?" + query).header("Authorization", token), 200);
    }

    private List<String> emails(JsonNode page) {
        List<String> out = new ArrayList<>();
        page.path("data").forEach(c -> out.add(c.path("email").asText()));
        return out;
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

    @Test
    void addsAContactAndShowsItsHistory() throws Exception {
        String vip = tag("VIP " + UUID.randomUUID());
        String address = email("ana");
        JsonNode created = create(
                token(),
                Map.of(
                        "contact",
                        Map.of(
                                "email", "  " + address.replace("example.com", "EXAMPLE.com") + " ",
                                "firstName", " Ana ",
                                "lastName", "Silva",
                                "phone", "+91 98765 43210",
                                "company", "Acme",
                                "country", "in",
                                "city", "Pune",
                                "dateOfBirth", "1990-04-01"),
                        "status",
                        "SUBSCRIBED",
                        "consent",
                        true,
                        "tagIds",
                        List.of(vip)),
                201);

        JsonNode c = created.path("data");
        assertThat(c.path("email").asText())
                .as("domain lower-cased, spaces trimmed")
                .isEqualTo(address);
        assertThat(c.path("firstName").asText()).isEqualTo("Ana");
        assertThat(c.path("country").asText()).isEqualTo("IN");
        assertThat(c.path("status").asText()).isEqualTo("SUBSCRIBED");
        assertThat(c.path("source").asText()).isEqualTo("MANUAL");
        assertThat(c.path("consentAt").isNull()).isFalse();
        assertThat(c.path("ownerName").asText()).isEqualTo("Mia Manager");
        assertThat(c.path("tags").path(0).path("id").asText()).isEqualTo(vip);
        String id = c.path("id").asText();

        JsonNode read = call(get(CONTACTS + "/" + id).header("Authorization", token()), 200);
        assertThat(read.path("data").path("dateOfBirth").asText()).isEqualTo("1990-04-01");

        JsonNode history = call(get(CONTACTS + "/" + id + "/status-history").header("Authorization", token()), 200);
        assertThat(history.path("data")).hasSize(1);
        assertThat(history.path("data").path(0).path("toStatus").asText()).isEqualTo("SUBSCRIBED");
        assertThat(history.path("data").path(0).path("changedByName").asText()).isEqualTo("Mia Manager");

        JsonNode activity = call(get(CONTACTS + "/" + id + "/activity").header("Authorization", token()), 200);
        List<String> types = new ArrayList<>();
        activity.path("data")
                .path("items")
                .forEach(a -> types.add(a.path("type").asText()));
        assertThat(types).containsExactly("TAGGED", "CREATED");

        assertThat(jdbc.queryForObject(
                        "select count(*) from audience_outbox_event where event_type = 'audit.entity.changed.v1'"
                                + " and payload->>'entityId' = ?",
                        Long.class,
                        id))
                .as("the new contact is in the audit log")
                .isEqualTo(1);
    }

    @Test
    void refusesDuplicatesAndBadValues() throws Exception {
        String address = email("dup");
        createContact(Map.of("email", address));

        JsonNode dup = create(token(), newContact(Map.of("email", address.toUpperCase())), 409);
        assertThat(dup.path("error").path("code").asText()).isEqualTo("CONTACT_EMAIL_TAKEN");

        JsonNode bad = create(
                token(),
                newContact(Map.of(
                        "email", "not-an-email", "phone", "call me", "country", "XX", "dateOfBirth", "2999-01-01")),
                422);
        List<String> fields = new ArrayList<>();
        bad.path("error")
                .path("details")
                .forEach(d -> fields.add(d.path("field").asText()));
        assertThat(fields).containsExactlyInAnyOrder("email", "phone", "country", "dateOfBirth");

        Map<String, Object> noConsent = new HashMap<>(newContact(Map.of("email", email("noconsent"))));
        noConsent.put("consent", false);
        assertThat(create(token(), noConsent, 422).path("error").path("code").asText())
                .isEqualTo("CONSENT_REQUIRED");

        Map<String, Object> bounced = new HashMap<>(newContact(Map.of("email", email("bounced"))));
        bounced.put("status", "BOUNCED");
        assertThat(create(token(), bounced, 422).path("error").path("code").asText())
                .isEqualTo("STATUS_NOT_SETTABLE");

        Map<String, Object> unsubscribed = new HashMap<>(newContact(Map.of("email", email("unsub"))));
        unsubscribed.put("status", "UNSUBSCRIBED");
        unsubscribed.put("consent", false);
        assertThat(create(token(), unsubscribed, 201)
                        .path("data")
                        .path("consentAt")
                        .isNull())
                .isTrue();
    }

    @Test
    void changesAttributesWithTheVersionSeen() throws Exception {
        String id = createContact(Map.of("email", email("edit"), "firstName", "Old"));
        long version = call(get(CONTACTS + "/" + id).header("Authorization", token()), 200)
                .path("data")
                .path("version")
                .asLong();
        String newAddress = email("edited");

        JsonNode changed = call(
                withJson(
                        put(CONTACTS + "/" + id).header("Authorization", token()),
                        Map.of(
                                "version",
                                version,
                                "contact",
                                Map.of("email", newAddress, "firstName", "New", "company", "Globex"))),
                200);
        assertThat(changed.path("data").path("firstName").asText()).isEqualTo("New");
        assertThat(changed.path("data").path("email").asText()).isEqualTo(newAddress);

        JsonNode stale = call(
                withJson(
                        put(CONTACTS + "/" + id).header("Authorization", token()),
                        Map.of("version", version, "contact", Map.of("email", newAddress))),
                409);
        assertThat(stale.path("error").path("code").asText()).isEqualTo("VERSION_CONFLICT");

        JsonNode activity = call(get(CONTACTS + "/" + id + "/activity").header("Authorization", token()), 200);
        JsonNode updated = activity.path("data").path("items").path(0);
        assertThat(updated.path("type").asText()).isEqualTo("UPDATED");
        assertThat(updated.path("details").path("fields").toString()).contains("email", "firstName", "company");
    }

    @Test
    void statusIsChangedByHandOnlyBetweenSubscribedAndUnsubscribed() throws Exception {
        String id = createContact(Map.of("email", email("status")));
        String path = CONTACTS + "/" + id + "/status";

        JsonNode off = call(
                withJson(
                        post(path).header("Authorization", token()),
                        Map.of("status", "UNSUBSCRIBED", "reason", "Asked by phone")),
                200);
        assertThat(off.path("data").path("status").asText()).isEqualTo("UNSUBSCRIBED");

        assertThat(call(
                                withJson(
                                        post(path).header("Authorization", token()),
                                        Map.of("status", "UNSUBSCRIBED", "reason", "Again")),
                                422)
                        .path("error")
                        .path("code")
                        .asText())
                .isEqualTo("STATUS_UNCHANGED");
        assertThat(call(
                                withJson(
                                        post(path).header("Authorization", token()),
                                        Map.of("status", "SUBSCRIBED", "reason", "Changed their mind")),
                                422)
                        .path("error")
                        .path("code")
                        .asText())
                .isEqualTo("CONSENT_REQUIRED");
        call(
                withJson(
                        post(path).header("Authorization", token()),
                        Map.of("status", "SUBSCRIBED", "reason", "Changed their mind", "consent", true)),
                200);
        assertThat(call(withJson(post(path).header("Authorization", token()), Map.of("status", "SUBSCRIBED")), 400))
                .as("a reason is required")
                .isNotNull();

        JsonNode history = call(get(CONTACTS + "/" + id + "/status-history").header("Authorization", token()), 200);
        assertThat(history.path("data")).hasSize(3);
        assertThat(history.path("data").path(0).path("reason").asText()).isEqualTo("Changed their mind");

        jdbc.update("update contact set status = 'BOUNCED' where id = ?::uuid", id);
        assertThat(call(
                                withJson(
                                        post(path).header("Authorization", token()),
                                        Map.of("status", "UNSUBSCRIBED", "reason", "x")),
                                422)
                        .path("error")
                        .path("code")
                        .asText())
                .isEqualTo("STATUS_LOCKED");
    }

    @Test
    void searchesFiltersAndSorts() throws Exception {
        String marker = "zq" + UUID.randomUUID().toString().substring(0, 6);
        String gold = tag("Gold " + marker);
        String a = createContact(Map.of("email", "a-" + marker + "@example.com", "country", "DE", "company", "Kappa"));
        createContact(Map.of("email", "b-" + marker + "@example.com", "country", "FR", "firstName", "Bea"));
        String c = createContact(Map.of("email", "c-" + marker + "@example.com", "country", "DE"));
        call(
                withJson(
                        put(CONTACTS + "/" + c + "/tags").header("Authorization", token()),
                        Map.of("tagIds", List.of(gold))),
                200);
        call(
                withJson(
                        post(CONTACTS + "/" + a + "/status").header("Authorization", token()),
                        Map.of("status", "UNSUBSCRIBED", "reason", "test")),
                200);

        assertThat(emails(list(token(), "q=" + marker + "&sort=email,asc")))
                .containsExactly(
                        "a-" + marker + "@example.com", "b-" + marker + "@example.com", "c-" + marker + "@example.com");
        assertThat(emails(list(token(), "q=" + marker + "&sort=email,desc")).getFirst())
                .startsWith("c-");
        assertThat(emails(list(token(), "q=" + marker + "&filter=country:eq:de")))
                .hasSize(2);
        assertThat(emails(list(token(), "q=" + marker + "&filter=status:eq:UNSUBSCRIBED")))
                .containsExactly("a-" + marker + "@example.com");
        assertThat(emails(list(token(), "filter=tagId:in:" + gold))).containsExactly("c-" + marker + "@example.com");
        assertThat(emails(list(token(), "q=kappa&filter=country:eq:DE"))).contains("a-" + marker + "@example.com");

        JsonNode page = list(token(), "q=" + marker + "&size=2&page=0");
        assertThat(page.path("data")).hasSize(2);
        assertThat(page.path("meta").path("totalElements").asLong()).isEqualTo(3);

        call(get(CONTACTS + "?filter=phone:eq:1").header("Authorization", token()), 400);
        call(get(CONTACTS + "?filter=status:eq:SLEEPY").header("Authorization", token()), 400);
        call(get(CONTACTS + "?cf=nope:eq:1").header("Authorization", token()), 400);

        JsonNode filters = call(get(CONTACTS + "/filters").header("Authorization", token()), 200);
        assertThat(filters.path("data").path("countries").toString()).contains("DE", "FR");
        assertThat(filters.path("data").path("statuses")).hasSize(6);
    }

    @Test
    void ownRecordsOnlyMeansOwnRecordsOnly() throws Exception {
        String marker = "own" + UUID.randomUUID().toString().substring(0, 6);
        TestJwt.Builder mine = TestJwt.user()
                .name("Olga Own")
                .perms(CONTACT_PERMS.toArray(String[]::new))
                .scopes(CONTACT_PERMS.stream().map(p -> p + "@OWN").toArray(String[]::new));
        String ownId = create(mine.bearer(), newContact(Map.of("email", "mine-" + marker + "@example.com")), 201)
                .path("data")
                .path("id")
                .asText();
        String othersId = createContact(Map.of("email", "theirs-" + marker + "@example.com"));

        assertThat(emails(list(mine.bearer(), "q=" + marker))).containsExactly("mine-" + marker + "@example.com");
        assertThat(emails(list(token(), "q=" + marker))).hasSize(2);
        call(get(CONTACTS + "/" + othersId).header("Authorization", mine.bearer()), 404);
        call(delete(CONTACTS + "/" + othersId).header("Authorization", mine.bearer()), 404);
        call(get(CONTACTS + "/" + ownId).header("Authorization", mine.bearer()), 200);

        JsonNode owners = call(get(CONTACTS + "/filters").header("Authorization", mine.bearer()), 200);
        assertThat(owners.path("data").path("owners")).hasSize(1);
        assertThat(owners.path("data").path("owners").path(0).path("name").asText())
                .isEqualTo("Olga Own");
    }

    @Test
    void deletedContactsCanBeRestoredThenAreRemovedForGood() throws Exception {
        String address = email("gone");
        String id = createContact(Map.of("email", address, "firstName", "Gone"));

        call(delete(CONTACTS + "/" + id).header("Authorization", token()), 204);
        call(get(CONTACTS + "/" + id).header("Authorization", token()), 404);
        JsonNode deleted = call(get(CONTACTS + "/deleted?size=100").header("Authorization", token()), 200);
        assertThat(deleted.path("data").toString()).contains(address);

        String again = createContact(Map.of("email", address));
        assertThat(call(post(CONTACTS + "/" + id + "/restore").header("Authorization", token()), 409)
                        .path("error")
                        .path("code")
                        .asText())
                .as("the address is in use again")
                .isEqualTo("CONTACT_EMAIL_TAKEN");
        call(delete(CONTACTS + "/" + again).header("Authorization", token()), 204);

        JsonNode restored = call(post(CONTACTS + "/" + id + "/restore").header("Authorization", token()), 200);
        assertThat(restored.path("data").path("firstName").asText()).isEqualTo("Gone");

        call(delete(CONTACTS + "/" + id).header("Authorization", token()), 204);
        jdbc.update("update contact set deleted_at = now() - interval '31 days' where id = ?::uuid", id);
        assertThat(service.purgeDeleted()).isPositive();
        assertThat(jdbc.queryForObject("select count(*) from contact where id = ?::uuid", Long.class, id))
                .isZero();
        assertThat(jdbc.queryForObject(
                        "select count(*) from audience_activity where subject_id = ?::uuid", Long.class, id))
                .isZero();
        assertThat(jdbc.queryForObject(
                        "select count(*) from audience_outbox_event where event_type = 'audit.entity.changed.v1'"
                                + " and payload->>'entityId' = ? and payload->>'action' = 'DELETE'",
                        Long.class,
                        id))
                .isEqualTo(1);
    }

    @Test
    void permissionsAreChecked() throws Exception {
        String viewer = TestJwt.user().perms("audience.contact.view").bearer();
        list(viewer, "size=1");
        create(viewer, newContact(Map.of("email", email("nope"))), 403);
        call(
                get(CONTACTS)
                        .header(
                                "Authorization",
                                TestJwt.user().perms("audience.tag.view").bearer()),
                403);
        call(get(CONTACTS), 401);
    }
}
