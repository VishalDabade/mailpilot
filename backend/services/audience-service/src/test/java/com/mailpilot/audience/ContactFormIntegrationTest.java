package com.mailpilot.audience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.audience.importing.application.ImportRunner;
import com.mailpilot.common.test.security.TestJwt;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;

/**
 * The configurable contact form: its defaults, showing, hiding, requiring and ordering fields, putting it
 * back, and required fields enforced on create, edit and import (job title and state included).
 */
class ContactFormIntegrationTest extends AudienceIntegrationTest {

    private static final String FORM = "/api/v1/audience/fields/form";
    private static final String CONTACTS = "/api/v1/audience/contacts";
    private static final String IMPORTS = "/api/v1/audience/imports";

    @Autowired
    private ImportRunner runner;

    @AfterEach
    void defaultForm() throws Exception {
        call(post(FORM + "/reset").header("Authorization", token()), 200);
    }

    private JsonNode saveForm(List<Map<String, Object>> fields, int status) throws Exception {
        return call(withJson(put(FORM).header("Authorization", token()), Map.of("fields", fields)), status);
    }

    private static Map<String, Object> std(String key, boolean shown, boolean required) {
        return Map.of("kind", "STANDARD", "key", key, "shown", shown, "required", required);
    }

    private static List<String> keys(JsonNode form) {
        List<String> out = new ArrayList<>();
        form.path("data").forEach(f -> out.add(f.path("key").asText()));
        return out;
    }

    private static JsonNode entry(JsonNode form, String key) {
        for (JsonNode f : form.path("data")) {
            if (f.path("key").asText().equals(key)) {
                return f;
            }
        }
        throw new AssertionError("no field " + key + " in " + form);
    }

    private String code(JsonNode error) {
        return error.path("error").path("code").asText();
    }

    @Test
    void startsWithTheDefaultsAndCanBeChangedAndPutBack() throws Exception {
        JsonNode form = call(get(FORM).header("Authorization", token()), 200);
        assertThat(keys(form))
                .startsWith(
                        "email",
                        "firstName",
                        "lastName",
                        "phone",
                        "company",
                        "jobTitle",
                        "country",
                        "state",
                        "city",
                        "dateOfBirth");
        assertThat(entry(form, "email").path("locked").asBoolean()).isTrue();
        assertThat(entry(form, "firstName").path("required").asBoolean()).isTrue();
        assertThat(entry(form, "jobTitle").path("label").asText()).isEqualTo("Job title");
        assertThat(entry(form, "jobTitle").path("required").asBoolean()).isFalse();

        JsonNode saved = saveForm(
                List.of(std("city", true, false), std("company", true, true), std("phone", false, false)), 200);
        assertThat(keys(saved)).startsWith("email", "city", "company", "phone", "firstName");
        assertThat(entry(saved, "company").path("required").asBoolean()).isTrue();
        assertThat(entry(saved, "phone").path("shown").asBoolean()).isFalse();
        assertThat(entry(saved, "firstName").path("required").asBoolean())
                .as("fields left out keep their settings")
                .isTrue();

        assertThat(code(saveForm(List.of(std("phone", false, true)), 422))).isEqualTo("HIDDEN_REQUIRED");
        assertThat(code(saveForm(List.of(std("email", false, false)), 422))).isEqualTo("EMAIL_LOCKED");
        assertThat(code(saveForm(List.of(std("nickname", true, false)), 422))).isEqualTo("UNKNOWN_FIELD");
        assertThat(code(saveForm(List.of(std("city", true, false), std("city", true, true)), 422)))
                .isEqualTo("FIELD_TWICE");

        String viewer = TestJwt.user().perms("audience.contact.view").bearer();
        call(get(FORM).header("Authorization", viewer), 200);
        call(withJson(put(FORM).header("Authorization", viewer), Map.of("fields", List.of())), 403);
        call(post(FORM + "/reset").header("Authorization", viewer), 403);

        JsonNode reset = call(post(FORM + "/reset").header("Authorization", token()), 200);
        assertThat(keys(reset)).startsWith("email", "firstName", "lastName", "phone", "company");
        assertThat(entry(reset, "company").path("required").asBoolean()).isFalse();
        assertThat(entry(reset, "phone").path("shown").asBoolean()).isTrue();
    }

    @Test
    void customFieldsShareTheOrderAndABuiltInLabelIsTaken() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        JsonNode field = call(
                        withJson(
                                post("/api/v1/audience/fields").header("Authorization", token()),
                                Map.of("label", "Region code " + run, "type", "TEXT")),
                        201)
                .path("data");
        String key = field.path("key").asText();
        assertThat(field.path("shown").asBoolean()).isTrue();

        JsonNode saved = saveForm(
                List.of(
                        Map.of("kind", "CUSTOM", "key", key, "shown", true, "required", true),
                        std("lastName", false, false)),
                200);
        assertThat(keys(saved)).startsWith("email", key, "lastName", "firstName");
        assertThat(entry(saved, key).path("kind").asText()).isEqualTo("CUSTOM");
        assertThat(entry(saved, key).path("required").asBoolean()).isTrue();

        call(
                withJson(
                        post("/api/v1/audience/fields").header("Authorization", token()),
                        Map.of("label", "state", "type", "TEXT")),
                409);

        saveForm(List.of(Map.of("kind", "CUSTOM", "key", key, "shown", false, "required", false)), 200);
        call(
                withJson(post(CONTACTS).header("Authorization", token()), newContact(Map.of("email", email("hidden")))),
                201);
    }

    @Test
    void requiredFieldsAreCheckedOnCreateAndEdit() throws Exception {
        saveForm(List.of(std("company", true, true)), 200);

        JsonNode noCompany = call(
                withJson(post(CONTACTS).header("Authorization", token()), newContact(Map.of("email", email("nc")))),
                422);
        assertThat(noCompany.path("error").path("details").toString()).contains("company", "REQUIRED");
        Map<String, Object> noName = new HashMap<>(Map.of("email", email("nn"), "company", "Acme"));
        noName.put("firstName", " ");
        assertThat(call(withJson(post(CONTACTS).header("Authorization", token()), newContact(noName)), 422)
                        .path("error")
                        .path("details")
                        .toString())
                .contains("firstName");

        JsonNode made = call(
                        withJson(
                                post(CONTACTS).header("Authorization", token()),
                                newContact(Map.of(
                                        "email", email("ok"),
                                        "company", "Acme",
                                        "jobTitle", "Marketing Manager",
                                        "state", "Maharashtra"))),
                        201)
                .path("data");
        assertThat(made.path("jobTitle").asText()).isEqualTo("Marketing Manager");
        assertThat(made.path("state").asText()).isEqualTo("Maharashtra");

        call(
                withJson(
                        put(CONTACTS + "/" + made.path("id").asText()).header("Authorization", token()),
                        Map.of(
                                "version",
                                made.path("version").asLong(),
                                "contact",
                                Map.of("email", made.path("email").asText(), "firstName", "Pat"))),
                422);
    }

    @Test
    void importsNeedTheRequiredColumnsAndValuesForNewContacts() throws Exception {
        saveForm(List.of(std("company", true, true)), 200);
        String known = email("known");
        call(
                withJson(
                        post(CONTACTS).header("Authorization", token()),
                        newContact(Map.of("email", known, "company", "Old Co"))),
                201);

        String noColumn = upload("Email,First name\n" + email("a") + ",Ann\n");
        JsonNode refused = call(
                withJson(
                        post(IMPORTS + "/" + noColumn + "/start").header("Authorization", token()),
                        choices(Map.of("0", "email", "1", "firstName"))),
                422);
        assertThat(code(refused)).isEqualTo("REQUIRED_FIELD_NOT_MAPPED");
        assertThat(refused.path("error").path("message").asText()).contains("Company");

        String fresh = email("fresh");
        String empty = email("empty");
        String id = upload("Email,First name,Company,Designation,Province\n"
                + fresh + ",Fay,New Co,Marketing Manager,Maharashtra\n"
                + empty + ",Eve,,,\n"
                + known + ",Kim,,,\n");
        JsonNode up = call(get(IMPORTS + "/" + id).header("Authorization", token()), 200)
                .path("data");
        assertThat(up.path("mapping").path("3").asText()).isEqualTo("jobTitle");
        assertThat(up.path("mapping").path("4").asText()).isEqualTo("state");
        Map<String, Object> c =
                choices(Map.of("0", "email", "1", "firstName", "2", "company", "3", "jobTitle", "4", "state"));
        c.put("duplicates", "UPDATE");
        call(withJson(post(IMPORTS + "/" + id + "/start").header("Authorization", token()), c), 200);
        while (runner.runNext()) {
            // every waiting import, this one included
        }
        JsonNode done = call(get(IMPORTS + "/" + id).header("Authorization", token()), 200)
                .path("data");
        assertThat(done.path("created").asInt()).as(done.toString()).isEqualTo(1);
        assertThat(done.path("failed").asInt())
                .as("the new row with no company")
                .isEqualTo(1);
        assertThat(done.path("updated").asInt())
                .as("the known contact keeps its company")
                .isEqualTo(1);

        JsonNode fay = byEmail(fresh);
        assertThat(fay.path("jobTitle").asText()).isEqualTo("Marketing Manager");
        assertThat(fay.path("state").asText()).isEqualTo("Maharashtra");
        assertThat(byEmail(known).path("company").asText()).isEqualTo("Old Co");
        assertThat(byEmail(empty).isMissingNode()).isTrue();
    }

    private String upload(String csv) throws Exception {
        return call(
                        multipart(IMPORTS)
                                .file(new MockMultipartFile(
                                        "file", "people.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8)))
                                .header("Authorization", token()),
                        201)
                .path("data")
                .path("id")
                .asText();
    }

    private static Map<String, Object> choices(Map<String, String> mapping) {
        Map<String, Object> c = new HashMap<>();
        c.put("mapping", mapping);
        c.put("duplicates", "SKIP");
        c.put("status", "SUBSCRIBED");
        c.put("consent", true);
        return c;
    }

    private JsonNode byEmail(String email) throws Exception {
        JsonNode row = call(get(CONTACTS).param("q", email).header("Authorization", token()), 200)
                .path("data")
                .path(0);
        if (row.isMissingNode()) {
            return row;
        }
        return call(get(CONTACTS + "/" + row.path("id").asText()).header("Authorization", token()), 200)
                .path("data");
    }
}
