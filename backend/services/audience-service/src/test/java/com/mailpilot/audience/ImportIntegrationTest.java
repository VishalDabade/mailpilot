package com.mailpilot.audience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.audience.importing.application.ImportRunner;
import com.mailpilot.common.test.security.TestJwt;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Imports: upload and suggested mapping, the checks before starting, the background run (new, known,
 * repeated and rejected rows; list, group and tags), the rejected-rows report, one audit event and one
 * notification per import, Excel files, cancelling, discarding, carrying on after a restart, and scope.
 */
class ImportIntegrationTest extends AudienceIntegrationTest {

    private static final String IMPORTS = "/api/v1/audience/imports";
    private static final String CONTACTS = "/api/v1/audience/contacts";
    private static final String FORM = "/api/v1/audience/fields/form";

    @Autowired
    private ImportRunner runner;

    /** These tests are about other things: their files need no first-name column. */
    @BeforeEach
    void firstNameOptional() throws Exception {
        Map<String, Object> firstName =
                Map.of("kind", "STANDARD", "key", "firstName", "shown", true, "required", false);
        call(withJson(put(FORM).header("Authorization", token()), Map.of("fields", List.of(firstName))), 200);
    }

    @AfterEach
    void defaultForm() throws Exception {
        call(post(FORM + "/reset").header("Authorization", token()), 200);
    }

    private JsonNode upload(String token, String name, byte[] content, int status) throws Exception {
        return call(
                multipart(IMPORTS)
                        .file(new MockMultipartFile("file", name, "application/octet-stream", content))
                        .header("Authorization", token),
                status);
    }

    private String uploadCsv(String csv) throws Exception {
        return upload(token(), "people.csv", csv.getBytes(StandardCharsets.UTF_8), 201)
                .path("data")
                .path("id")
                .asText();
    }

    private JsonNode start(String token, String id, Map<String, Object> choices, int status) throws Exception {
        return call(withJson(post(IMPORTS + "/" + id + "/start").header("Authorization", token), choices), status);
    }

    private JsonNode runAndGet(String id) throws Exception {
        while (runner.runNext()) {
            // every waiting import, this one included
        }
        return call(get(IMPORTS + "/" + id).header("Authorization", token()), 200)
                .path("data");
    }

    private static Map<String, Object> choices(Map<String, String> mapping, String duplicates) {
        Map<String, Object> c = new HashMap<>();
        c.put("mapping", mapping);
        c.put("duplicates", duplicates);
        c.put("status", "SUBSCRIBED");
        c.put("consent", true);
        return c;
    }

    private JsonNode contactByEmail(String email) throws Exception {
        MvcResult r = mvc.perform(get(CONTACTS).param("q", email).header("Authorization", token()))
                .andReturn();
        JsonNode row =
                json.readTree(r.getResponse().getContentAsString()).path("data").path(0);
        if (row.isMissingNode()) {
            return row;
        }
        return call(get(CONTACTS + "/" + row.path("id").asText()).header("Authorization", token()), 200)
                .path("data");
    }

    private String create(String path, Map<String, Object> body) throws Exception {
        return call(withJson(post(path).header("Authorization", token()), body), 201)
                .path("data")
                .path("id")
                .asText();
    }

    @Test
    void importsNewAndKnownContactsWithListGroupAndTags() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String known = "known-" + suffix + "@example.com";
        call(
                withJson(
                        post(CONTACTS).header("Authorization", token()),
                        newContact(Map.of("email", known, "firstName", "Kim"))),
                201);
        String list = create("/api/v1/audience/lists", Map.of("name", "Imported " + suffix));
        String group = create("/api/v1/audience/groups", Map.of("name", "Imported " + suffix));
        String tag = create("/api/v1/audience/tags", Map.of("name", "fair-" + suffix));

        String csv = "E-mail;First name;Surname;Country;Tags\r\n"
                + "ann-" + suffix + "@example.com;Ann;\"Lee; Jr\";India;vip-" + suffix + "\r\n"
                + known + ";;Known;;\r\n"
                + "not-an-address;Bad;Row;;\r\n"
                + ";;;;\r\n"
                + "ANN-" + suffix + "@example.com;Again;;;\r\n"
                + "\"bo-" + suffix + "@example.com\";\"Bo\";;DE;\r\n";
        JsonNode uploaded = upload(token(), "fair.csv", csv.getBytes(StandardCharsets.UTF_8), 201)
                .path("data");
        assertThat(uploaded.path("status").asText()).isEqualTo("UPLOADED");
        assertThat(uploaded.path("columns").toString())
                .isEqualTo("[\"E-mail\",\"First name\",\"Surname\",\"Country\",\"Tags\"]");
        assertThat(uploaded.path("sample")).hasSize(5);
        JsonNode suggested = uploaded.path("mapping");
        assertThat(suggested.path("0").asText()).isEqualTo("email");
        assertThat(suggested.path("1").asText()).isEqualTo("firstName");
        assertThat(suggested.path("2").asText()).isEqualTo("lastName");
        assertThat(suggested.path("3").asText()).isEqualTo("country");
        assertThat(suggested.path("4").asText()).isEqualTo("tags");
        String id = uploaded.path("id").asText();

        Map<String, String> mapping = new HashMap<>();
        suggested
                .fields()
                .forEachRemaining(e -> mapping.put(e.getKey(), e.getValue().asText()));
        Map<String, Object> c = choices(mapping, "UPDATE");
        c.put("listId", list);
        c.put("groupId", group);
        c.put("tagIds", List.of(tag));
        JsonNode queued = start(token(), id, c, 200).path("data");
        assertThat(queued.path("status").asText()).isEqualTo("QUEUED");
        start(token(), id, c, 409);

        JsonNode done = runAndGet(id);
        assertThat(done.path("status").asText()).isEqualTo("DONE");
        assertThat(done.path("totalRows").asInt()).isEqualTo(5);
        assertThat(done.path("created").asInt()).isEqualTo(2);
        assertThat(done.path("updated").asInt()).isEqualTo(1);
        assertThat(done.path("skipped").asInt()).as("the repeated address").isEqualTo(1);
        assertThat(done.path("failed").asInt()).isEqualTo(1);
        assertThat(done.path("processedRows").asInt()).isEqualTo(5);

        JsonNode ann = contactByEmail("ann-" + suffix + "@example.com");
        assertThat(ann.path("lastName").asText()).isEqualTo("Lee; Jr");
        assertThat(ann.path("country").asText()).isEqualTo("IN");
        assertThat(ann.path("status").asText()).isEqualTo("SUBSCRIBED");
        assertThat(ann.path("source").asText()).isEqualTo("IMPORT");
        List<String> annTags = new ArrayList<>();
        ann.path("tags").forEach(t -> annTags.add(t.path("name").asText()));
        assertThat(annTags).containsExactlyInAnyOrder("fair-" + suffix, "vip-" + suffix);
        assertThat(ann.path("lists").path(0).path("id").asText()).isEqualTo(list);
        assertThat(ann.path("groups").path(0).path("id").asText()).isEqualTo(group);

        JsonNode kim = contactByEmail(known);
        assertThat(kim.path("firstName").asText())
                .as("not emptied by a blank cell")
                .isEqualTo("Kim");
        assertThat(kim.path("lastName").asText()).isEqualTo("Known");
        assertThat(kim.path("lists").path(0).path("id").asText()).isEqualTo(list);

        JsonNode bo = contactByEmail("bo-" + suffix + "@example.com");
        assertThat(bo.path("country").asText()).isEqualTo("DE");

        String report = mvc.perform(get(IMPORTS + "/" + id + "/errors").header("Authorization", token()))
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(report).contains("Row,Email,Problem").contains("4,not-an-address,");
        // the rejected row with its values by field, to correct and import again
        JsonNode rejected = call(get(IMPORTS + "/" + id + "/rejected").header("Authorization", token()), 200)
                .path("data");
        assertThat(rejected).hasSize(1);
        assertThat(rejected.path(0).path("row").asInt()).isEqualTo(4);
        assertThat(rejected.path(0).path("problem").asText()).isNotBlank();
        assertThat(rejected.path(0).path("values").path("email").asText()).isEqualTo("not-an-address");

        String annId = ann.path("id").asText();
        JsonNode activity = call(get(CONTACTS + "/" + annId + "/activity").header("Authorization", token()), 200);
        List<String> types = new ArrayList<>();
        activity.path("data")
                .path("items")
                .forEach(a -> types.add(a.path("type").asText()));
        assertThat(types).contains("CREATED", "ADDED_TO_LIST", "ADDED_TO_GROUP");

        assertThat(jdbc.queryForObject(
                        "select count(*) from audience_outbox_event where event_type = 'audit.entity.changed.v1'"
                                + " and payload->>'entityId' = ?",
                        Long.class,
                        annId))
                .as("no audit event per imported contact")
                .isZero();
        assertThat(jdbc.queryForObject(
                        "select count(*) from audience_outbox_event where event_type = 'audit.entity.changed.v1'"
                                + " and payload->>'entityType' = 'ContactImport' and payload->>'entityId' = ?",
                        Long.class,
                        id))
                .as("one audit event for the import")
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(
                        "select count(*) from audience_outbox_event where subject = 'notification/audience.import_finished'"
                                + " and payload->'params'->>'file' = 'fair.csv' and payload->'params'->>'created' = '2'",
                        Long.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("select file_key from contact_import where id = ?::uuid", String.class, id))
                .as("the file is removed once imported")
                .isNull();
    }

    @Test
    void skipLeavesKnownContactsAlone() throws Exception {
        String known = email("kept");
        call(
                withJson(
                        post(CONTACTS).header("Authorization", token()),
                        newContact(Map.of("email", known, "firstName", "Kept"))),
                201);
        String id = uploadCsv("email,first_name\n" + known + ",Changed\n");
        Map<String, Object> c = choices(Map.of("0", "email", "1", "firstName"), "SKIP");
        c.put("status", "UNSUBSCRIBED");
        c.put("consent", false);
        start(token(), id, c, 200);
        JsonNode done = runAndGet(id);
        assertThat(done.path("skipped").asInt()).isEqualTo(1);
        assertThat(contactByEmail(known).path("firstName").asText()).isEqualTo("Kept");
        assertThat(contactByEmail(known).path("status").asText()).isEqualTo("SUBSCRIBED");
    }

    @Test
    void refusesBadFilesAndChoices() throws Exception {
        upload(token(), "people.pdf", "x".getBytes(StandardCharsets.UTF_8), 422);
        JsonNode notText = upload(token(), "people.csv", new byte[] {(byte) 0xC3, (byte) 0x28, 10}, 422);
        assertThat(notText.path("error").path("code").asText()).isEqualTo("FILE_UNREADABLE");
        upload(token(), "people.xlsx", "not a workbook".getBytes(StandardCharsets.UTF_8), 422);

        String id = uploadCsv("Name,Address\nAnn,ann@example.com\n");
        JsonNode noEmail = start(token(), id, choices(Map.of("0", "firstName"), "SKIP"), 422);
        assertThat(noEmail.path("error").path("code").asText()).isEqualTo("EMAIL_NOT_MAPPED");
        JsonNode twice = start(token(), id, choices(Map.of("0", "email", "1", "email"), "SKIP"), 422);
        assertThat(twice.path("error").path("code").asText()).isEqualTo("FIELD_MAPPED_TWICE");
        JsonNode unknown = start(token(), id, choices(Map.of("1", "email", "0", "custom:nothing"), "SKIP"), 422);
        assertThat(unknown.path("error").path("code").asText()).isEqualTo("UNKNOWN_FIELD");
        Map<String, Object> noConsent = choices(Map.of("1", "email"), "SKIP");
        noConsent.put("consent", false);
        assertThat(start(token(), id, noConsent, 422).path("error").path("code").asText())
                .isEqualTo("CONSENT_REQUIRED");
        Map<String, Object> missingList = choices(Map.of("1", "email"), "SKIP");
        missingList.put("listId", UUID.randomUUID());
        start(token(), id, missingList, 404);

        String importOnly = TestJwt.user().perms("audience.contact.import").bearer();
        String theirs = upload(importOnly, "mine.csv", "email\na@example.com\n".getBytes(StandardCharsets.UTF_8), 201)
                .path("data")
                .path("id")
                .asText();
        start(importOnly, theirs, choices(Map.of("0", "email"), "UPDATE"), 403);

        String noImport = TestJwt.user().perms("audience.contact.create").bearer();
        upload(noImport, "people.csv", "email\n".getBytes(StandardCharsets.UTF_8), 403);

        call(delete(IMPORTS + "/" + id).header("Authorization", token()), 204);
        call(get(IMPORTS + "/" + id).header("Authorization", token()), 404);
    }

    @Test
    void readsExcelFilesWithDates() throws Exception {
        String a = email("xl");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Workbook book = new Workbook(out, "MailPilot", "1.0")) {
            Worksheet sheet = book.newWorksheet("People");
            sheet.value(0, 0, "Email Address");
            sheet.value(0, 1, "Birthday");
            sheet.value(0, 2, "Mobile");
            sheet.value(1, 0, a);
            sheet.value(1, 1, java.time.LocalDate.of(1990, 4, 1));
            sheet.value(1, 2, 9876543210L);
        }
        JsonNode up = upload(token(), "people.xlsx", out.toByteArray(), 201).path("data");
        assertThat(up.path("fileType").asText()).isEqualTo("XLSX");
        assertThat(up.path("mapping").path("1").asText()).isEqualTo("dateOfBirth");
        assertThat(up.path("mapping").path("2").asText()).isEqualTo("phone");
        String id = up.path("id").asText();
        start(token(), id, choices(Map.of("0", "email", "1", "dateOfBirth", "2", "phone"), "SKIP"), 200);
        JsonNode done = runAndGet(id);
        assertThat(done.path("created").asInt()).as(done.toString()).isEqualTo(1);
        JsonNode c = contactByEmail(a);
        assertThat(c.path("dateOfBirth").asText()).isEqualTo("1990-04-01");
        assertThat(c.path("phone").asText()).isEqualTo("9876543210");
    }

    @Test
    void cancelsAndCarriesOnAfterARestart() throws Exception {
        String waiting = uploadCsv("email\n" + email("w") + "\n");
        start(token(), waiting, choices(Map.of("0", "email"), "SKIP"), 200);
        JsonNode cancelled = call(post(IMPORTS + "/" + waiting + "/cancel").header("Authorization", token()), 200)
                .path("data");
        assertThat(cancelled.path("status").asText()).isEqualTo("CANCELLED");
        call(post(IMPORTS + "/" + waiting + "/cancel").header("Authorization", token()), 409);

        String first = email("first");
        String second = email("second");
        String id = uploadCsv("email\n" + first + "\n" + second + "\n");
        start(token(), id, choices(Map.of("0", "email"), "SKIP"), 200);
        // As if the service stopped while running, after row 2 (the first address) was saved.
        jdbc.update(
                "update contact_import set status = 'RUNNING', next_row = 2, total_rows = 2,"
                        + " created_count = 1 where id = ?::uuid",
                id);
        assertThat(runner.resumeInterrupted()).isGreaterThanOrEqualTo(1);
        JsonNode done = runAndGet(id);
        assertThat(done.path("status").asText()).isEqualTo("DONE");
        assertThat(done.path("created").asInt()).isEqualTo(2);
        assertThat(contactByEmail(first).path("id").isMissingNode())
                .as("row 2 was not imported again")
                .isTrue();
        assertThat(contactByEmail(second).path("email").asText()).isEqualTo(second);
    }

    @Test
    void importsLargeFilesInBatches() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 8);
        StringBuilder csv = new StringBuilder("email,first name\n");
        for (int n = 0; n < 2500; n++) {
            csv.append("bulk-")
                    .append(run)
                    .append('-')
                    .append(n)
                    .append("@example.com,P")
                    .append(n)
                    .append('\n');
        }
        String id = uploadCsv(csv.toString());
        start(token(), id, choices(Map.of("0", "email", "1", "firstName"), "SKIP"), 200);
        JsonNode done = runAndGet(id);
        assertThat(done.path("totalRows").asInt()).isEqualTo(2500);
        assertThat(done.path("created").asInt()).isEqualTo(2500);
        assertThat(jdbc.queryForObject(
                        "select count(*) from contact where email like ?", Long.class, "bulk-" + run + "-%"))
                .isEqualTo(2500);
        assertThat(jdbc.queryForObject(
                        "select count(*) from contact_status_change c join contact k on k.id = c.contact_id"
                                + " where k.email like ? and c.reason = 'Imported from people.csv'",
                        Long.class,
                        "bulk-" + run + "-%"))
                .isEqualTo(2500);
    }

    @Test
    void sampleFilesImportAsTheyAre() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        for (Map<String, Object> field : List.of(
                Map.<String, Object>of("label", "Seats " + run, "type", "NUMBER"),
                Map.<String, Object>of("label", "Renewal " + run, "type", "DATE"),
                Map.<String, Object>of("label", "Paying " + run, "type", "BOOLEAN"),
                Map.<String, Object>of(
                        "label", "Plan " + run, "type", "CHOICE", "choices", List.of("Gold", "Silver")))) {
            call(withJson(post("/api/v1/audience/fields").header("Authorization", token()), field), 201);
        }

        for (String format : List.of("CSV", "XLSX")) {
            MvcResult r = mvc.perform(
                            get(IMPORTS + "/sample").param("format", format).header("Authorization", token()))
                    .andReturn();
            assertThat(r.getResponse().getStatus()).isEqualTo(200);
            String name = format.equals("CSV") ? "contacts-import-sample.csv" : "contacts-import-sample.xlsx";
            assertThat(r.getResponse().getHeader("Content-Disposition")).contains(name);
            byte[] file = r.getResponse().getContentAsByteArray();
            if (format.equals("CSV")) {
                assertThat(new String(file, StandardCharsets.UTF_8))
                        .startsWith(
                                "\uFEFFEmail,First name,Last name,Phone,Company,Job title,Country,State,City,Date of birth,Tags,")
                        .contains("Seats " + run, "Plan " + run, "ana.silva@example.com");
            }

            JsonNode up = upload(token(), name, file, 201).path("data");
            int columns = up.path("columns").size();
            assertThat(up.path("mapping").size())
                    .as("every column is matched by itself")
                    .isEqualTo(columns);
            assertThat(up.path("sample")).hasSize(3);
            Map<String, String> mapping = new HashMap<>();
            up.path("mapping")
                    .fields()
                    .forEachRemaining(e -> mapping.put(e.getKey(), e.getValue().asText()));
            JsonNode done = runAndGet(upAndStart(up.path("id").asText(), mapping));
            assertThat(done.path("failed").asInt()).as(format + " " + done).isZero();
            assertThat(done.path("created").asInt() + done.path("skipped").asInt())
                    .isEqualTo(3);
        }
        JsonNode ana = contactByEmail("ana.silva@example.com");
        assertThat(ana.path("phone").asText()).isEqualTo("+91 98765 43210");
        assertThat(ana.path("dateOfBirth").asText()).isEqualTo("1990-04-01");
        assertThat(ana.path("country").asText()).isEqualTo("IN");
        assertThat(contactByEmail("ben.carter@example.com").path("country").asText())
                .isEqualTo("GB");
        call(get(IMPORTS + "/sample").param("format", "PDF").header("Authorization", token()), 422);
    }

    private String upAndStart(String id, Map<String, String> mapping) throws Exception {
        start(token(), id, choices(mapping, "SKIP"), 200);
        return id;
    }

    @Test
    void ownScopeSeesOnlyOwnImports() throws Exception {
        String theirs = uploadCsv("email\nx@example.com\n");
        TestJwt.Builder own = TestJwt.user()
                .perms("audience.contact.import", "audience.contact.view")
                .scopes("audience.contact.import@OWN", "audience.contact.view@OWN");
        String mine = upload(own.bearer(), "mine.csv", "email\ny@example.com\n".getBytes(StandardCharsets.UTF_8), 201)
                .path("data")
                .path("id")
                .asText();
        call(get(IMPORTS + "/" + theirs).header("Authorization", own.bearer()), 404);
        JsonNode list = call(get(IMPORTS).header("Authorization", own.bearer()), 200);
        List<String> ids = new ArrayList<>();
        list.path("data").forEach(i -> ids.add(i.path("id").asText()));
        assertThat(ids).containsExactly(mine);
    }
}
