package com.mailpilot.audience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.audience.list.application.ListService;
import com.mailpilot.common.test.security.TestJwt;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Lists: create, rename, add, remove and move contacts, the contact filter, scope, delete and restore. */
class ListIntegrationTest extends AudienceIntegrationTest {

    private static final String LISTS = "/api/v1/audience/lists";
    private static final String CONTACTS = "/api/v1/audience/contacts";

    @Autowired
    private ListService service;

    private String newList(String token, String name) throws Exception {
        return call(withJson(post(LISTS).header("Authorization", token), Map.of("name", name)), 201)
                .path("data")
                .path("id")
                .asText();
    }

    private String contact(String token, String who) throws Exception {
        return call(
                        withJson(
                                post(CONTACTS).header("Authorization", token), newContact(Map.of("email", email(who)))),
                        201)
                .path("data")
                .path("id")
                .asText();
    }

    private JsonNode members(String token, String list, String action, List<String> ids, int status) throws Exception {
        return call(
                withJson(
                        post(LISTS + "/" + list + "/contacts" + action).header("Authorization", token),
                        Map.of("contactIds", ids)),
                status);
    }

    private List<String> contactsOn(String list) throws Exception {
        JsonNode page =
                call(get(CONTACTS + "?size=100&filter=listId:eq:" + list).header("Authorization", token()), 200);
        List<String> out = new ArrayList<>();
        page.path("data").forEach(c -> out.add(c.path("id").asText()));
        return out;
    }

    private List<String> activityTypes(String kind, String id) throws Exception {
        JsonNode page =
                call(get("/api/v1/audience/" + kind + "/" + id + "/activity").header("Authorization", token()), 200);
        List<String> out = new ArrayList<>();
        page.path("data").path("items").forEach(a -> out.add(a.path("type").asText()));
        return out;
    }

    private static String unique(String name) {
        return name + " " + UUID.randomUUID().toString().substring(0, 8);
    }

    @Test
    void createsRenamesAndRefusesTakenNames() throws Exception {
        String name = unique("Newsletter");
        JsonNode created = call(
                withJson(
                        post(LISTS).header("Authorization", token()),
                        Map.of("name", "  " + name + "  ", "description", "Monthly news")),
                201);
        String id = created.path("data").path("id").asText();
        assertThat(created.path("data").path("name").asText()).isEqualTo(name);
        assertThat(created.path("data").path("contacts").asLong()).isZero();
        assertThat(created.path("data").path("ownerName").asText()).isEqualTo("Mia Manager");

        JsonNode taken =
                call(withJson(post(LISTS).header("Authorization", token()), Map.of("name", name.toUpperCase())), 409);
        assertThat(taken.path("error").path("code").asText()).isEqualTo("LIST_NAME_TAKEN");
        call(withJson(post(LISTS).header("Authorization", token()), Map.of("name", "  ")), 422);

        String renamed = unique("Weekly");
        JsonNode updated = call(
                withJson(
                        put(LISTS + "/" + id).header("Authorization", token()),
                        Map.of("version", 0, "name", renamed, "description", "")),
                200);
        assertThat(updated.path("data").path("name").asText()).isEqualTo(renamed);
        assertThat(updated.path("data").path("description").isNull()).isTrue();
        call(
                withJson(put(LISTS + "/" + id).header("Authorization", token()), Map.of("version", 0, "name", "Stale")),
                409);

        JsonNode found = call(get(LISTS + "?q=" + renamed.substring(7)).header("Authorization", token()), 200);
        assertThat(found.path("data")).hasSize(1);
        assertThat(activityTypes("lists", id)).containsExactly("UPDATED", "CREATED");
    }

    @Test
    void addsRemovesAndMovesContacts() throws Exception {
        String from = newList(token(), unique("Leads"));
        String to = newList(token(), unique("Customers"));
        String a = contact(token(), "a");
        String b = contact(token(), "b");
        String c = contact(token(), "c");
        String gone = contact(token(), "gone");
        call(delete(CONTACTS + "/" + gone).header("Authorization", token()), 204);

        JsonNode added = members(
                token(), from, "", List.of(a, b, c, gone, UUID.randomUUID().toString()), 200);
        assertThat(added.path("data").path("added").asInt()).isEqualTo(3);
        assertThat(added.path("data").path("skipped").asInt()).isEqualTo(2);
        JsonNode again = members(token(), from, "", List.of(a, b), 200);
        assertThat(again.path("data").path("added").asInt()).isZero();
        assertThat(again.path("data").path("alreadyOn").asInt()).isEqualTo(2);
        assertThat(contactsOn(from)).containsExactlyInAnyOrder(a, b, c);

        JsonNode list = call(get(LISTS + "/" + from).header("Authorization", token()), 200);
        assertThat(list.path("data").path("contacts").asLong()).isEqualTo(3);
        assertThat(list.path("data").path("subscribed").asLong()).isEqualTo(3);

        members(token(), to, "", List.of(b), 200);
        JsonNode moved = call(
                withJson(
                        post(LISTS + "/" + from + "/contacts/move").header("Authorization", token()),
                        Map.of("contactIds", List.of(a, b), "toListId", to)),
                200);
        assertThat(moved.path("data").path("moved").asInt()).isEqualTo(2);
        assertThat(moved.path("data").path("alreadyOnTarget").asInt()).isEqualTo(1);
        assertThat(contactsOn(from)).containsExactly(c);
        assertThat(contactsOn(to)).containsExactlyInAnyOrder(a, b);
        assertThat(jdbc.queryForObject(
                        "select source from list_member where list_id = ?::uuid and contact_id = ?::uuid",
                        String.class,
                        to,
                        a))
                .isEqualTo("MOVE");

        JsonNode removed = members(token(), from, "/remove", List.of(c, a), 200);
        assertThat(removed.path("data").path("removed").asInt()).isEqualTo(1);
        assertThat(removed.path("data").path("notOnList").asInt()).isEqualTo(1);
        assertThat(contactsOn(from)).isEmpty();

        JsonNode contactA = call(get(CONTACTS + "/" + a).header("Authorization", token()), 200);
        assertThat(contactA.path("data").path("lists")).hasSize(1);
        assertThat(contactA.path("data").path("lists").get(0).path("id").asText())
                .isEqualTo(to);
        assertThat(activityTypes("contacts", a)).startsWith("MOVED_BETWEEN_LISTS", "ADDED_TO_LIST");
        assertThat(activityTypes("contacts", c)).startsWith("REMOVED_FROM_LIST", "ADDED_TO_LIST");
        assertThat(activityTypes("lists", from))
                .containsExactly("CONTACTS_REMOVED", "CONTACTS_MOVED_OUT", "CONTACTS_ADDED", "CREATED");
        assertThat(activityTypes("lists", to)).containsExactly("CONTACTS_MOVED_IN", "CONTACTS_ADDED", "CREATED");

        JsonNode same = call(
                withJson(
                        post(LISTS + "/" + to + "/contacts/move").header("Authorization", token()),
                        Map.of("contactIds", List.of(a), "toListId", to)),
                422);
        assertThat(same.path("error").path("code").asText()).isEqualTo("SAME_LIST");
    }

    @Test
    void limitsOneChangeToAThousandContacts() throws Exception {
        String id = newList(token(), unique("Big"));
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 1001; i++) {
            many.add(UUID.randomUUID().toString());
        }
        members(token(), id, "", many, 400);
        members(token(), id, "", List.of(), 400);
    }

    @Test
    void addsAThousandContactsInOneGo() throws Exception {
        String id = newList(token(), unique("Bulk"));
        String marker = UUID.randomUUID().toString().substring(0, 8);
        UUID owner = UUID.randomUUID();
        jdbc.update(
                "insert into contact (id, email, status, status_changed_at, source, custom, owner_name,"
                        + " created_at, created_by, updated_at, updated_by, version)"
                        + " select gen_random_uuid(), 'bulk-' || ? || '-' || n || '@example.com', 'SUBSCRIBED', now(),"
                        + " 'API', '{}'::jsonb, 'Bulk', now(), ?, now(), ?, 0 from generate_series(1, 1000) n",
                marker,
                owner,
                owner);
        List<String> ids = jdbc.queryForList(
                "select id::text from contact where email like ?", String.class, "bulk-" + marker + "-%");
        JsonNode added = members(token(), id, "", ids, 200);
        assertThat(added.path("data").path("added").asInt()).isEqualTo(1000);
        assertThat(jdbc.queryForObject(
                        "select count(*) from audience_activity where type = 'ADDED_TO_LIST' and details->>'listId' = ?",
                        Integer.class,
                        id))
                .isEqualTo(1000);
    }

    @Test
    void ownRecordsOnlyCoversListsAndTheirContacts() throws Exception {
        String others = newList(token(), unique("Others"));
        String theirContact = contact(token(), "theirs");
        List<String> perms = List.of(
                "audience.list.view",
                "audience.list.create",
                "audience.list.update",
                "audience.list.delete",
                "audience.contact.view",
                "audience.contact.create");
        TestJwt.Builder mine = TestJwt.user()
                .name("Olga Own")
                .perms(perms.toArray(String[]::new))
                .scopes(perms.stream().map(p -> p + "@OWN").toArray(String[]::new));
        String own = newList(mine.bearer(), unique("Mine"));
        String myContact = contact(mine.bearer(), "mine");

        call(get(LISTS + "/" + others).header("Authorization", mine.bearer()), 404);
        members(mine.bearer(), others, "", List.of(myContact), 404);
        JsonNode page = call(get(LISTS + "?size=100").header("Authorization", mine.bearer()), 200);
        assertThat(page.path("data")).hasSize(1);
        JsonNode added = members(mine.bearer(), own, "", List.of(myContact, theirContact), 200);
        assertThat(added.path("data").path("added").asInt()).isEqualTo(1);
        assertThat(added.path("data").path("skipped").asInt()).isEqualTo(1);

        JsonNode options = call(get(LISTS + "/all?editable=true").header("Authorization", mine.bearer()), 200);
        assertThat(options.path("data")).hasSize(1);

        String noContacts = TestJwt.user().perms("audience.list.update").bearer();
        members(noContacts, others, "", List.of(theirContact), 403);
    }

    @Test
    void deletedListsCanBeRestoredThenAreRemoved() throws Exception {
        String name = unique("Old");
        String id = newList(token(), name);
        String member = contact(token(), "member");
        members(token(), id, "", List.of(member), 200);

        call(delete(LISTS + "/" + id).header("Authorization", token()), 204);
        call(get(LISTS + "/" + id).header("Authorization", token()), 404);
        JsonNode contact = call(get(CONTACTS + "/" + member).header("Authorization", token()), 200);
        assertThat(contact.path("data").path("lists")).isEmpty();
        JsonNode deleted = call(get(LISTS + "/deleted?size=100").header("Authorization", token()), 200);
        assertThat(deleted.path("data").toString()).contains(id);

        String taken = newList(token(), name);
        assertThat(call(post(LISTS + "/" + id + "/restore").header("Authorization", token()), 409)
                        .path("error")
                        .path("code")
                        .asText())
                .isEqualTo("LIST_NAME_TAKEN");
        call(delete(LISTS + "/" + taken).header("Authorization", token()), 204);
        JsonNode restored = call(post(LISTS + "/" + id + "/restore").header("Authorization", token()), 200);
        assertThat(restored.path("data").path("contacts").asLong()).isEqualTo(1);

        call(delete(LISTS + "/" + id).header("Authorization", token()), 204);
        jdbc.update("update contact_list set deleted_at = now() - interval '31 days' where id = ?::uuid", id);
        assertThat(service.purgeDeleted()).isPositive();
        assertThat(jdbc.queryForObject("select count(*) from list_member where list_id = ?::uuid", Integer.class, id))
                .isZero();
        assertThat(jdbc.queryForObject("select count(*) from contact where id = ?::uuid", Integer.class, member))
                .isOne();
    }
}
