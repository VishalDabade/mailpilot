package com.mailpilot.audience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.test.security.TestJwt;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Segments: nested AND/OR rules on attributes, location, custom fields, dates and membership; dynamic
 * segments following the contacts, static ones keeping their snapshot until refreshed; use in the recipient
 * picker; and the checks on rules.
 */
class SegmentIntegrationTest extends AudienceIntegrationTest {

    private static final String BASE = "/api/v1/audience";
    private static final String SEGMENTS = BASE + "/segments";

    private String contact(String name, String company, String city, String country) throws Exception {
        Map<String, Object> c = new HashMap<>();
        c.put("email", email(name));
        c.put("company", company);
        if (city != null) {
            c.put("city", city);
        }
        if (country != null) {
            c.put("country", country);
        }
        return call(withJson(post(BASE + "/contacts").header("Authorization", token()), newContact(c)), 201)
                .path("data")
                .path("id")
                .asText();
    }

    private static Map<String, Object> rule(String field, String op, String... values) {
        return Map.of("field", field, "op", op, "values", List.of(values));
    }

    private static Map<String, Object> all(Object... conditions) {
        return Map.of("match", "ALL", "conditions", List.of(conditions));
    }

    private static Map<String, Object> any(Object... conditions) {
        return Map.of("match", "ANY", "conditions", List.of(conditions));
    }

    private JsonNode preview(Map<String, Object> definition, int status) throws Exception {
        return call(
                withJson(
                        post(SEGMENTS + "/preview?size=50").header("Authorization", token()),
                        Map.of("definition", definition)),
                status);
    }

    private long matching(Map<String, Object> definition) throws Exception {
        return preview(definition, 200)
                .path("data")
                .path("count")
                .path("matching")
                .asLong();
    }

    private JsonNode create(String name, String kind, Map<String, Object> definition, int status) throws Exception {
        return call(
                withJson(
                        post(SEGMENTS).header("Authorization", token()),
                        Map.of("name", name, "kind", kind, "definition", definition)),
                status);
    }

    private JsonNode segment(String id) throws Exception {
        return call(get(SEGMENTS + "/" + id).header("Authorization", token()), 200)
                .path("data");
    }

    private static String code(JsonNode error) {
        return error.path("error").path("code").asText();
    }

    @Test
    void nestedRulesDynamicAndStaticSegmentsAndRecipients() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        String company = "Seg " + run;
        List<String> ids = new ArrayList<>();
        ids.add(contact("s0", company, "Pune", "IN"));
        ids.add(contact("s1", company, "Mumbai", "IN"));
        ids.add(contact("s2", company, "Paris", "FR"));
        ids.add(contact("s3", company, null, "US"));
        ids.add(contact("s4", company, "Pune", "IN"));
        jdbc.update("update contact set status = 'UNSUBSCRIBED' where id = cast(? as uuid)", ids.get(4));
        String list = call(
                        withJson(
                                post(BASE + "/lists").header("Authorization", token()),
                                Map.of("name", "Seg list " + run)),
                        201)
                .path("data")
                .path("id")
                .asText();
        call(
                withJson(
                        post(BASE + "/lists/" + list + "/contacts").header("Authorization", token()),
                        Map.of("contactIds", List.of(ids.get(2)))),
                200);

        Map<String, Object> company1 = rule("company", "IS", company.toUpperCase());
        // company AND (city is Pune OR (country FR AND on the list)): s0, s2, s4
        Map<String, Object> rules = all(
                company1, any(rule("city", "IS", "pune"), all(rule("country", "IN", "fr"), rule("list", "IN", list))));
        JsonNode p = preview(rules, 200).path("data");
        assertThat(p.path("count").path("matching").asLong()).isEqualTo(3);
        assertThat(p.path("count").path("eligible").asLong())
                .as("s4 is unsubscribed")
                .isEqualTo(2);
        assertThat(p.path("count").path("byStatus").path("UNSUBSCRIBED").asLong())
                .isEqualTo(1);
        assertThat(p.path("contacts").size()).isEqualTo(3);

        assertThat(matching(all(company1, rule("city", "IS_NOT", "Pune"))))
                .as("no city counts as not Pune")
                .isEqualTo(3);
        assertThat(matching(all(company1, rule("city", "IS_EMPTY")))).isEqualTo(1);
        assertThat(matching(all(company1, rule("country", "NOT_IN", "IN")))).isEqualTo(2);
        assertThat(matching(all(company1, rule("list", "NOT_IN", list)))).isEqualTo(4);
        assertThat(matching(all(company1, rule("createdAt", "IN_LAST", "1")))).isEqualTo(5);
        assertThat(matching(all(company1, rule("createdAt", "MORE_THAN_AGO", "1"))))
                .isZero();
        assertThat(matching(all(company1, rule("status", "IN", "SUBSCRIBED")))).isEqualTo(4);
        assertThat(matching(all(company1, rule("email", "CONTAINS", "s1-")))).isEqualTo(1);

        JsonNode field = call(
                        withJson(
                                post(BASE + "/fields").header("Authorization", token()),
                                Map.of("label", "Score " + run, "type", "NUMBER")),
                        201)
                .path("data");
        String key = field.path("key").asText();
        jdbc.update(
                "update contact set custom = jsonb_build_object(?, 10) where id = cast(? as uuid)", key, ids.get(0));
        jdbc.update(
                "update contact set custom = jsonb_build_object(?, 50) where id = cast(? as uuid)", key, ids.get(1));
        assertThat(matching(all(company1, rule("custom." + key, "GT", "20")))).isEqualTo(1);
        assertThat(matching(all(company1, rule("custom." + key, "BETWEEN", "5", "20"))))
                .isEqualTo(1);
        assertThat(matching(all(company1, rule("custom." + key, "IS_EMPTY")))).isEqualTo(3);
        assertThat(matching(all(company1, rule("custom." + key, "NEQ", "10")))).isEqualTo(4);

        // a dynamic segment follows the contacts; a static one keeps its snapshot until refreshed
        JsonNode dyn = create("Pune or Paris " + run, "DYNAMIC", rules, 201).path("data");
        String dynId = dyn.path("id").asText();
        assertThat(dyn.path("contacts").asLong()).isEqualTo(3);
        assertThat(dyn.path("conditions").asInt()).isEqualTo(4);
        JsonNode stat = create("Pune snapshot " + run, "STATIC", rules, 201).path("data");
        String statId = stat.path("id").asText();
        assertThat(stat.path("contacts").asLong()).isEqualTo(3);
        assertThat(stat.path("snapshotAt").isNull()).isFalse();

        jdbc.update("update contact set city = 'Pune' where id = cast(? as uuid)", ids.get(1));
        assertThat(segment(dynId).path("contacts").asLong()).isEqualTo(4);
        assertThat(segment(statId).path("contacts").asLong()).isEqualTo(3);
        JsonNode refreshed = call(post(SEGMENTS + "/" + statId + "/refresh").header("Authorization", token()), 200)
                .path("data");
        assertThat(refreshed.path("contacts").asLong()).isEqualTo(4);

        JsonNode members = call(get(SEGMENTS + "/" + dynId + "/contacts?q=s1-").header("Authorization", token()), 200);
        assertThat(members.path("data").size()).isEqualTo(1);
        assertThat(members.path("data").path(0).path("id").asText()).isEqualTo(ids.get(1));

        // recipients: the dynamic segment (s0 s1 s2 s4), less the list (s2), subscribed only (not s4)
        Map<String, Object> selection = new HashMap<>();
        selection.put("segments", List.of(dynId));
        selection.put("excludeLists", List.of(list));
        JsonNode count = call(
                        withJson(post(BASE + "/recipients/count").header("Authorization", token()), selection), 200)
                .path("data");
        assertThat(count.path("eligible").asLong()).isEqualTo(2);
        assertThat(count.path("chosen").path(0).path("kind").asText()).isEqualTo("SEGMENT");
        JsonNode recipients =
                call(withJson(post(BASE + "/recipients/preview").header("Authorization", token()), selection), 200);
        assertThat(recipients.path("meta").path("totalElements").asLong()).isEqualTo(2);
        Map<String, Object> leaveOut = new HashMap<>();
        leaveOut.put("lists", List.of(list));
        leaveOut.put("excludeSegments", List.of(statId));
        assertThat(call(withJson(post(BASE + "/recipients/count").header("Authorization", token()), leaveOut), 200)
                        .path("data")
                        .path("eligible")
                        .asLong())
                .as("s2 is in the static segment")
                .isZero();

        // editing: making the static segment dynamic drops its snapshot
        JsonNode edited = call(
                        withJson(
                                put(SEGMENTS + "/" + statId).header("Authorization", token()),
                                Map.of(
                                        "version",
                                        refreshed.path("version").asLong(),
                                        "name",
                                        "Pune live " + run,
                                        "kind",
                                        "DYNAMIC",
                                        "definition",
                                        all(company1, rule("city", "IS", "Pune")))),
                        200)
                .path("data");
        assertThat(edited.path("snapshotAt").isNull()).isTrue();
        assertThat(edited.path("contacts").asLong()).isEqualTo(3);

        JsonNode copy = call(post(SEGMENTS + "/" + dynId + "/copy").header("Authorization", token()), 201)
                .path("data");
        assertThat(copy.path("name").asText()).isEqualTo("Copy of Pune or Paris " + run);
        assertThat(copy.path("contacts").asLong()).isEqualTo(4);

        JsonNode activity = call(get(SEGMENTS + "/" + statId + "/activity").header("Authorization", token()), 200)
                .path("data")
                .path("items");
        assertThat(activity.path(0).path("type").asText()).isEqualTo("UPDATED");

        // a deleted custom field: its condition matches no one and is reported
        String scored = create("Scored " + run, "DYNAMIC", all(company1, rule("custom." + key, "GT", "1")), 201)
                .path("data")
                .path("id")
                .asText();
        call(delete(BASE + "/fields/" + field.path("id").asText()).header("Authorization", token()), 204);
        JsonNode broken = segment(scored);
        assertThat(broken.path("contacts").asLong()).isZero();
        assertThat(broken.path("problems").size()).isEqualTo(1);

        for (String id : List.of(dynId, statId, scored, copy.path("id").asText())) {
            call(delete(SEGMENTS + "/" + id).header("Authorization", token()), 204);
        }
        call(get(SEGMENTS + "/" + dynId).header("Authorization", token()), 404);
    }

    @Test
    void refusesRulesThatMakeNoSense() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        Map<String, Object> ok = all(rule("city", "IS", "Pune"));

        assertThat(code(create("Empty " + run, "DYNAMIC", all(), 422))).isEqualTo("NO_CONDITIONS");
        assertThat(code(create("Bad " + run, "DYNAMIC", all(rule("shoeSize", "IS", "9")), 422)))
                .isEqualTo("INVALID_RULE");
        assertThat(code(create("Bad " + run, "DYNAMIC", all(rule("city", "GT", "9")), 422)))
                .isEqualTo("INVALID_RULE");
        assertThat(code(create("Bad " + run, "DYNAMIC", all(rule("createdAt", "IN_LAST", "soon")), 422)))
                .isEqualTo("INVALID_RULE");
        assertThat(code(create("Bad " + run, "DYNAMIC", all(rule("city", "IS")), 422)))
                .isEqualTo("INVALID_RULE");
        assertThat(code(create("Bad " + run, "DYNAMIC", all(any(all(any(rule("city", "IS", "x"))))), 422)))
                .as("four levels deep")
                .isEqualTo("INVALID_RULE");
        assertThat(code(create(
                        "Bad " + run,
                        "DYNAMIC",
                        all(rule("list", "IN", UUID.randomUUID().toString())),
                        422)))
                .isEqualTo("UNKNOWN_REFERENCE");
        assertThat(code(preview(all(rule("status", "IN", "HAPPY")), 422))).isEqualTo("INVALID_RULE");
        JsonNode countOnly = call(
                withJson(post(SEGMENTS + "/preview?size=0").header("Authorization", token()), Map.of("definition", ok)),
                200);
        assertThat(countOnly.path("data").path("contacts").size()).isZero();
        assertThat(preview(all(), 200)
                        .path("data")
                        .path("count")
                        .path("matching")
                        .asLong())
                .as("no conditions preview everyone")
                .isNotNegative();

        String id = create("Pune people " + run, "DYNAMIC", ok, 201)
                .path("data")
                .path("id")
                .asText();
        assertThat(code(create("PUNE PEOPLE " + run, "DYNAMIC", ok, 409))).isEqualTo("SEGMENT_NAME_TAKEN");
        assertThat(code(call(post(SEGMENTS + "/" + id + "/refresh").header("Authorization", token()), 422)))
                .isEqualTo("NOT_STATIC");

        String viewer = TestJwt.user().perms("audience.segment.view").bearer();
        call(get(SEGMENTS + "/" + id).header("Authorization", viewer), 200);
        call(get(SEGMENTS + "/" + id + "/contacts").header("Authorization", viewer), 403);
        call(
                withJson(
                        post(SEGMENTS).header("Authorization", viewer),
                        Map.of("name", "Nope " + run, "definition", ok)),
                403);
        call(delete(SEGMENTS + "/" + id).header("Authorization", viewer), 403);
        String noLists = TestJwt.user()
                .perms("audience.segment.view", "audience.segment.create")
                .bearer();
        String list = call(
                        withJson(
                                post(BASE + "/lists").header("Authorization", token()),
                                Map.of("name", "Hidden " + run)),
                        201)
                .path("data")
                .path("id")
                .asText();
        call(
                withJson(
                        post(SEGMENTS).header("Authorization", noLists),
                        Map.of("name", "Nope " + run, "definition", all(rule("list", "IN", list)))),
                403);

        JsonNode fields = call(get(SEGMENTS + "/fields").header("Authorization", token()), 200)
                .path("data");
        assertThat(fields.path(0).path("key").asText()).isEqualTo("email");
        call(delete(SEGMENTS + "/" + id).header("Authorization", token()), 204);
    }
}
