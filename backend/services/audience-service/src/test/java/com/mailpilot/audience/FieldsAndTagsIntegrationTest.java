package com.mailpilot.audience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Custom fields (values checked, filterable, removed with the field) and tags. */
class FieldsAndTagsIntegrationTest extends AudienceIntegrationTest {

    private static final String FIELDS = "/api/v1/audience/fields";
    private static final String TAGS = "/api/v1/audience/tags";
    private static final String CONTACTS = "/api/v1/audience/contacts";

    private JsonNode field(Map<String, Object> body, int status) throws Exception {
        return call(withJson(post(FIELDS).header("Authorization", token()), body), status);
    }

    private String contact(String email, Map<String, Object> custom) throws Exception {
        return call(
                        withJson(
                                post(CONTACTS).header("Authorization", token()),
                                newContact(Map.of("email", email, "custom", custom))),
                        201)
                .path("data")
                .path("id")
                .asText();
    }

    @Test
    void customFieldsCheckValuesAndCanBeFilteredOn() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        JsonNode plan = field(
                        Map.of(
                                "label",
                                "Plan " + suffix,
                                "type",
                                "choice",
                                "choices",
                                List.of("Free", "Pro", " pro ", "")),
                        201)
                .path("data");
        assertThat(plan.path("key").asText()).isEqualTo("plan_" + suffix);
        assertThat(plan.path("choices").toString())
                .as("blank and repeated choices dropped")
                .isEqualTo("[\"Free\",\"Pro\"]");
        JsonNode seats =
                field(Map.of("label", "Seats " + suffix, "type", "NUMBER"), 201).path("data");
        JsonNode renewal =
                field(Map.of("label", "Renewal " + suffix, "type", "DATE"), 201).path("data");
        String planKey = plan.path("key").asText();
        String seatsKey = seats.path("key").asText();
        String renewalKey = renewal.path("key").asText();

        assertThat(field(Map.of("label", "plan " + suffix.toUpperCase(), "type", "TEXT"), 409)
                        .path("error")
                        .path("code")
                        .asText())
                .isEqualTo("FIELD_LABEL_TAKEN");
        field(Map.of("label", "Odd " + suffix, "type", "COLOUR"), 422);
        field(Map.of("label", "Empty choice " + suffix, "type", "CHOICE"), 422);

        String marker = "cf" + suffix;
        contact("a-" + marker + "@example.com", Map.of(planKey, "pro", seatsKey, "12", renewalKey, "2027-01-31"));
        contact("b-" + marker + "@example.com", Map.of(planKey, "Free", seatsKey, 3));
        JsonNode stored = call(get(CONTACTS + "?q=a-" + marker).header("Authorization", token()), 200)
                .path("data")
                .path(0)
                .path("custom");
        assertThat(stored.path(planKey).asText())
                .as("spelled as the field does")
                .isEqualTo("Pro");
        assertThat(stored.path(seatsKey).isNumber()).isTrue();

        JsonNode bad = call(
                withJson(
                        post(CONTACTS).header("Authorization", token()),
                        newContact(Map.of(
                                "email",
                                "c-" + marker + "@example.com",
                                "custom",
                                Map.of(planKey, "Gold", seatsKey, "many", renewalKey, "31/01/2027", "nope", 1)))),
                422);
        List<String> problems = new ArrayList<>();
        bad.path("error")
                .path("details")
                .forEach(d -> problems.add(d.path("field").asText()));
        assertThat(problems)
                .containsExactlyInAnyOrder(
                        "custom." + planKey, "custom." + seatsKey, "custom." + renewalKey, "custom.nope");

        assertThat(emails("q=" + marker + "&cf=" + seatsKey + ":gt:5")).containsExactly("a-" + marker + "@example.com");
        assertThat(emails("q=" + marker + "&cf=" + planKey + ":eq:free"))
                .containsExactly("b-" + marker + "@example.com");
        assertThat(emails("q=" + marker + "&cf=" + renewalKey + ":null:true"))
                .containsExactly("b-" + marker + "@example.com");
        assertThat(emails("q=" + marker + "&cf=" + renewalKey + ":gte:2027-01-01"))
                .containsExactly("a-" + marker + "@example.com");
        call(get(CONTACTS + "?cf=" + seatsKey + ":gt:lots").header("Authorization", token()), 400);

        // a required field must be filled from now on
        long version = plan.path("version").asLong();
        call(
                withJson(
                        put(FIELDS + "/" + plan.path("id").asText()).header("Authorization", token()),
                        Map.of(
                                "version",
                                version,
                                "field",
                                Map.of(
                                        "label",
                                        "Plan " + suffix,
                                        "choices",
                                        List.of("Free", "Pro", "Team"),
                                        "required",
                                        true))),
                200);
        JsonNode missing = call(
                withJson(post(CONTACTS).header("Authorization", token()), newContact(Map.of("email", email("req")))),
                422);
        assertThat(missing.path("error").path("details").path(0).path("code").asText())
                .isEqualTo("REQUIRED");

        // deleting a field takes its value off every contact
        call(delete(FIELDS + "/" + plan.path("id").asText()).header("Authorization", token()), 204);
        assertThat(jdbc.queryForObject(
                        "select count(*) from contact where jsonb_exists(custom, ?)", Long.class, planKey))
                .isZero();
    }

    @Test
    void fieldsArePutInOrder() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        String first = field(Map.of("label", "First " + suffix, "type", "TEXT"), 201)
                .path("data")
                .path("id")
                .asText();
        String second = field(Map.of("label", "Second " + suffix, "type", "BOOLEAN"), 201)
                .path("data")
                .path("id")
                .asText();

        JsonNode ordered = call(
                withJson(
                        put(FIELDS + "/order").header("Authorization", token()), Map.of("ids", List.of(second, first))),
                200);
        List<String> ids = new ArrayList<>();
        ordered.path("data").forEach(f -> ids.add(f.path("id").asText()));
        assertThat(ids.subList(0, 2)).containsExactly(second, first);
        call(get(FIELDS).header("Authorization", token()), 200);
    }

    @Test
    void tagsHaveUniqueNamesCountsAndComeOffWhenDeleted() throws Exception {
        String name = "Lead " + UUID.randomUUID().toString().substring(0, 6);
        JsonNode created = call(
                        withJson(post(TAGS).header("Authorization", token()), Map.of("name", name, "color", "green")),
                        201)
                .path("data");
        String id = created.path("id").asText();
        call(withJson(post(TAGS).header("Authorization", token()), Map.of("name", name.toUpperCase())), 409);
        call(withJson(post(TAGS).header("Authorization", token()), Map.of("name", name + "x", "color", "pink")), 422);

        String contactId = contact(email("tagged"), Map.of());
        call(
                withJson(
                        put(CONTACTS + "/" + contactId + "/tags").header("Authorization", token()),
                        Map.of("tagIds", List.of(id))),
                200);
        JsonNode listed = call(get(TAGS).header("Authorization", token()), 200);
        JsonNode mine = null;
        for (JsonNode t : listed.path("data")) {
            if (t.path("id").asText().equals(id)) {
                mine = t;
            }
        }
        assertThat(mine).isNotNull();
        assertThat(mine.path("contacts").asLong()).isEqualTo(1);

        JsonNode renamed = call(
                withJson(
                        put(TAGS + "/" + id).header("Authorization", token()),
                        Map.of("version", created.path("version").asLong(), "name", name + " renamed", "color", "red")),
                200);
        assertThat(renamed.path("data").path("name").asText()).endsWith("renamed");

        call(delete(TAGS + "/" + id).header("Authorization", token()), 204);
        JsonNode contact = call(get(CONTACTS + "/" + contactId).header("Authorization", token()), 200);
        assertThat(contact.path("data").path("tags")).isEmpty();

        call(
                withJson(
                        put(CONTACTS + "/" + contactId + "/tags").header("Authorization", token()),
                        Map.of("tagIds", List.of(id))),
                422);
    }

    private List<String> emails(String query) throws Exception {
        List<String> out = new ArrayList<>();
        call(get(CONTACTS + "?" + query).header("Authorization", token()), 200)
                .path("data")
                .forEach(c -> out.add(c.path("email").asText()));
        return out;
    }
}
