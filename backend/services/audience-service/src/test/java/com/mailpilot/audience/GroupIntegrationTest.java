package com.mailpilot.audience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.audience.group.application.GroupService;
import com.mailpilot.common.test.security.TestJwt;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Groups: settings and categories, filters, add (chosen contacts and whole lists), remove, move, duplicate,
 * the contact filter and timelines, scope, delete and restore.
 */
class GroupIntegrationTest extends AudienceIntegrationTest {

    private static final String GROUPS = "/api/v1/audience/groups";
    private static final String CONTACTS = "/api/v1/audience/contacts";

    @Autowired
    private GroupService service;

    private JsonNode newGroup(String token, Map<String, Object> body, int status) throws Exception {
        return call(withJson(post(GROUPS).header("Authorization", token), body), status);
    }

    private String group(String token, String name) throws Exception {
        return newGroup(token, Map.of("name", name), 201)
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

    private JsonNode members(String token, String group, String action, Object body, int status) throws Exception {
        return call(
                withJson(post(GROUPS + "/" + group + "/contacts" + action).header("Authorization", token), body),
                status);
    }

    private List<String> contactsIn(String group) throws Exception {
        JsonNode page =
                call(get(CONTACTS + "?size=100&filter=groupId:eq:" + group).header("Authorization", token()), 200);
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
    void keepsSettingsAndOneSpellingPerCategory() throws Exception {
        String category = unique("Region");
        String name = unique("North");
        JsonNode created = newGroup(
                token(),
                Map.of(
                        "name",
                        " " + name + " ",
                        "description",
                        "Customers in the north",
                        "category",
                        category,
                        "color",
                        "green",
                        "status",
                        "ACTIVE"),
                201);
        String id = created.path("data").path("id").asText();
        assertThat(created.path("data").path("name").asText()).isEqualTo(name);
        assertThat(created.path("data").path("color").asText()).isEqualTo("green");

        JsonNode second = newGroup(
                token(),
                Map.of("name", unique("South"), "category", category.toUpperCase(), "status", "INACTIVE"),
                201);
        assertThat(second.path("data").path("category").asText()).isEqualTo(category);
        assertThat(second.path("data").path("color").asText()).isEqualTo("blue");

        assertThat(newGroup(token(), Map.of("name", name.toLowerCase()), 409)
                        .path("error")
                        .path("code")
                        .asText())
                .isEqualTo("GROUP_NAME_TAKEN");
        assertThat(newGroup(token(), Map.of("name", unique("X"), "color", "plaid"), 422)
                        .path("error")
                        .path("code")
                        .asText())
                .isEqualTo("INVALID_COLOR");

        JsonNode categories = call(get(GROUPS + "/categories").header("Authorization", token()), 200);
        assertThat(categories.path("data").toString()).contains(category);

        JsonNode inCategory = call(
                get(GROUPS)
                        .param("size", "100")
                        .param("filter", "category:eq:" + category)
                        .header("Authorization", token()),
                200);
        assertThat(inCategory.path("data")).hasSize(2);
        JsonNode active = call(
                get(GROUPS + "?size=100&filter=status:eq:ACTIVE&q=" + name.substring(6))
                        .header("Authorization", token()),
                200);
        assertThat(active.path("data")).hasSize(1);

        Map<String, Object> change = new HashMap<>(Map.of("name", name, "category", category, "color", "red"));
        change.put("status", "INACTIVE");
        JsonNode updated = call(
                withJson(
                        put(GROUPS + "/" + id).header("Authorization", token()), Map.of("version", 0, "group", change)),
                200);
        assertThat(updated.path("data").path("status").asText()).isEqualTo("INACTIVE");
        assertThat(updated.path("data").path("description").isNull()).isTrue();
        assertThat(activityTypes("groups", id)).containsExactly("UPDATED", "CREATED");
    }

    @Test
    void addsRemovesAndMovesContacts() throws Exception {
        String from = group(token(), unique("Leads"));
        String to = group(token(), unique("Customers"));
        String a = contact(token(), "a");
        String b = contact(token(), "b");
        String c = contact(token(), "c");

        JsonNode added = members(
                token(),
                from,
                "",
                Map.of("contactIds", List.of(a, b, c, UUID.randomUUID().toString())),
                200);
        assertThat(added.path("data").path("added").asLong()).isEqualTo(3);
        assertThat(added.path("data").path("skipped").asLong()).isEqualTo(1);
        assertThat(members(token(), from, "", Map.of("contactIds", List.of(a)), 200)
                        .path("data")
                        .path("alreadyIn")
                        .asLong())
                .isEqualTo(1);
        assertThat(contactsIn(from)).containsExactlyInAnyOrder(a, b, c);

        members(token(), to, "", Map.of("contactIds", List.of(b)), 200);
        JsonNode moved = members(token(), from, "/move", Map.of("contactIds", List.of(a, b), "toGroupId", to), 200);
        assertThat(moved.path("data").path("moved").asLong()).isEqualTo(2);
        assertThat(moved.path("data").path("alreadyInTarget").asLong()).isEqualTo(1);
        assertThat(contactsIn(from)).containsExactly(c);
        assertThat(contactsIn(to)).containsExactlyInAnyOrder(a, b);

        JsonNode removed = members(token(), from, "/remove", Map.of("contactIds", List.of(c, a)), 200);
        assertThat(removed.path("data").path("removed").asLong()).isEqualTo(1);
        assertThat(removed.path("data").path("notInGroup").asLong()).isEqualTo(1);

        JsonNode contactA = call(get(CONTACTS + "/" + a).header("Authorization", token()), 200);
        assertThat(contactA.path("data").path("groups")).hasSize(1);
        assertThat(contactA.path("data").path("groups").get(0).path("id").asText())
                .isEqualTo(to);
        assertThat(activityTypes("contacts", a)).startsWith("MOVED_BETWEEN_GROUPS", "ADDED_TO_GROUP");
        assertThat(activityTypes("contacts", c)).startsWith("REMOVED_FROM_GROUP", "ADDED_TO_GROUP");
        assertThat(activityTypes("groups", to)).containsExactly("CONTACTS_MOVED_IN", "CONTACTS_ADDED", "CREATED");

        JsonNode entry = call(get(CONTACTS + "/" + a + "/activity").header("Authorization", token()), 200)
                .path("data")
                .path("items")
                .get(0);
        assertThat(entry.path("details").path("to").asText()).isNotBlank();
        assertThat(entry.path("actorName").asText()).isEqualTo("Mia Manager");
        assertThat(entry.path("id").asText().charAt(14)).isEqualTo('7');

        assertThat(members(token(), to, "/move", Map.of("contactIds", List.of(a), "toGroupId", to), 422)
                        .path("error")
                        .path("code")
                        .asText())
                .isEqualTo("SAME_GROUP");
    }

    @Test
    void addsEveryContactOfSomeLists() throws Exception {
        String a = contact(token(), "la");
        String b = contact(token(), "lb");
        String c = contact(token(), "lc");
        List<String> lists = new ArrayList<>();
        for (List<String> on : List.of(List.of(a, b), List.of(b, c))) {
            String list = call(
                            withJson(
                                    post("/api/v1/audience/lists").header("Authorization", token()),
                                    Map.of("name", unique("List"))),
                            201)
                    .path("data")
                    .path("id")
                    .asText();
            call(
                    withJson(
                            post("/api/v1/audience/lists/" + list + "/contacts").header("Authorization", token()),
                            Map.of("contactIds", on)),
                    200);
            lists.add(list);
        }
        String id = group(token(), unique("From lists"));
        members(token(), id, "", Map.of("contactIds", List.of(a)), 200);

        JsonNode added = members(token(), id, "/from-lists", Map.of("listIds", lists), 200);
        assertThat(added.path("data").path("added").asLong()).isEqualTo(2);
        assertThat(added.path("data").path("alreadyIn").asLong()).isEqualTo(1);
        assertThat(contactsIn(id)).containsExactlyInAnyOrder(a, b, c);
        assertThat(jdbc.queryForObject(
                        "select source from group_member where group_id = ?::uuid and contact_id = ?::uuid",
                        String.class,
                        id,
                        c))
                .isEqualTo("LIST");

        members(token(), id, "/from-lists", Map.of("listIds", List.of(UUID.randomUUID())), 422);
    }

    @Test
    void duplicatesAGroupWithItsContacts() throws Exception {
        String id = newGroup(token(), Map.of("name", unique("Original"), "category", "Events", "color", "purple"), 201)
                .path("data")
                .path("id")
                .asText();
        String a = contact(token(), "da");
        String b = contact(token(), "db");
        members(token(), id, "", Map.of("contactIds", List.of(a, b)), 200);

        String name = unique("Copy");
        JsonNode copy = call(
                withJson(post(GROUPS + "/" + id + "/duplicate").header("Authorization", token()), Map.of("name", name)),
                201);
        String copyId = copy.path("data").path("id").asText();
        assertThat(copy.path("data").path("contacts").asLong()).isEqualTo(2);
        assertThat(copy.path("data").path("color").asText()).isEqualTo("purple");
        assertThat(copy.path("data").path("category").asText()).isEqualTo("Events");
        assertThat(contactsIn(copyId)).containsExactlyInAnyOrder(a, b);
        assertThat(contactsIn(id)).containsExactlyInAnyOrder(a, b);
        assertThat(activityTypes("groups", copyId)).containsExactly("CREATED");
        assertThat(activityTypes("contacts", a)).first().isEqualTo("ADDED_TO_GROUP");
    }

    @Test
    void addsAThousandContactsInOneGo() throws Exception {
        String id = group(token(), unique("Bulk"));
        String marker = UUID.randomUUID().toString().substring(0, 8);
        UUID owner = UUID.randomUUID();
        jdbc.update(
                "insert into contact (id, email, status, status_changed_at, source, custom, owner_name,"
                        + " created_at, created_by, updated_at, updated_by, version)"
                        + " select gen_random_uuid(), 'gbulk-' || ? || '-' || n || '@example.com', 'SUBSCRIBED', now(),"
                        + " 'API', '{}'::jsonb, 'Bulk', now(), ?, now(), ?, 0 from generate_series(1, 1000) n",
                marker,
                owner,
                owner);
        List<String> ids = jdbc.queryForList(
                "select id::text from contact where email like ?", String.class, "gbulk-" + marker + "-%");
        assertThat(members(token(), id, "", Map.of("contactIds", ids), 200)
                        .path("data")
                        .path("added")
                        .asLong())
                .isEqualTo(1000);
        assertThat(jdbc.queryForObject(
                        "select count(*) from audience_activity where type = 'ADDED_TO_GROUP' and details->>'groupId' = ?",
                        Integer.class,
                        id))
                .isEqualTo(1000);
        List<String> many = new ArrayList<>(ids);
        many.add(UUID.randomUUID().toString());
        members(token(), id, "", Map.of("contactIds", many), 400);
    }

    @Test
    void ownRecordsOnlyCoversGroupsAndTheirContacts() throws Exception {
        String others = group(token(), unique("Others"));
        String theirContact = contact(token(), "theirs");
        List<String> perms = List.of(
                "audience.group.view",
                "audience.group.create",
                "audience.group.update",
                "audience.group.delete",
                "audience.contact.view",
                "audience.contact.create");
        TestJwt.Builder mine = TestJwt.user()
                .name("Olga Own")
                .perms(perms.toArray(String[]::new))
                .scopes(perms.stream().map(p -> p + "@OWN").toArray(String[]::new));
        String own = group(mine.bearer(), unique("Mine"));
        String myContact = contact(mine.bearer(), "mine");

        call(get(GROUPS + "/" + others).header("Authorization", mine.bearer()), 404);
        members(mine.bearer(), others, "", Map.of("contactIds", List.of(myContact)), 404);
        assertThat(call(get(GROUPS + "?size=100").header("Authorization", mine.bearer()), 200)
                        .path("data"))
                .hasSize(1);
        JsonNode added = members(mine.bearer(), own, "", Map.of("contactIds", List.of(myContact, theirContact)), 200);
        assertThat(added.path("data").path("added").asLong()).isEqualTo(1);
        assertThat(added.path("data").path("skipped").asLong()).isEqualTo(1);

        String noContacts = TestJwt.user().perms("audience.group.update").bearer();
        members(noContacts, others, "", Map.of("contactIds", List.of(theirContact)), 403);
        String noLists = TestJwt.user()
                .perms("audience.group.update", "audience.contact.view")
                .bearer();
        members(noLists, others, "/from-lists", Map.of("listIds", List.of(UUID.randomUUID())), 403);
    }

    @Test
    void deletedGroupsCanBeRestoredThenAreRemoved() throws Exception {
        String name = unique("Old");
        String id = group(token(), name);
        String member = contact(token(), "member");
        members(token(), id, "", Map.of("contactIds", List.of(member)), 200);

        call(delete(GROUPS + "/" + id).header("Authorization", token()), 204);
        call(get(GROUPS + "/" + id).header("Authorization", token()), 404);
        assertThat(call(get(CONTACTS + "/" + member).header("Authorization", token()), 200)
                        .path("data")
                        .path("groups"))
                .isEmpty();

        String taken = group(token(), name);
        assertThat(call(post(GROUPS + "/" + id + "/restore").header("Authorization", token()), 409)
                        .path("error")
                        .path("code")
                        .asText())
                .isEqualTo("GROUP_NAME_TAKEN");
        call(delete(GROUPS + "/" + taken).header("Authorization", token()), 204);
        JsonNode restored = call(post(GROUPS + "/" + id + "/restore").header("Authorization", token()), 200);
        assertThat(restored.path("data").path("contacts").asLong()).isEqualTo(1);

        call(delete(GROUPS + "/" + id).header("Authorization", token()), 204);
        jdbc.update("update contact_group set deleted_at = now() - interval '31 days' where id = ?::uuid", id);
        assertThat(service.purgeDeleted()).isPositive();
        assertThat(jdbc.queryForObject("select count(*) from group_member where group_id = ?::uuid", Integer.class, id))
                .isZero();
        assertThat(jdbc.queryForObject("select count(*) from contact where id = ?::uuid", Integer.class, member))
                .isOne();
    }
}
