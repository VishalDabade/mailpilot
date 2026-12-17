package com.mailpilot.audience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.audience.exporting.application.ExportRunner;
import com.mailpilot.audience.exporting.application.ExportService;
import com.mailpilot.common.test.security.TestJwt;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.Row;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Exports: a list's contacts as CSV (tags, lists, custom values, formula guard), chosen contacts as
 * Excel, a large export in the background with a notification, the checks, scope, the audit log, and
 * files removed after 7 days.
 */
class ExportIntegrationTest extends AudienceIntegrationTest {

    private static final String EXPORTS = "/api/v1/audience/exports";
    private static final String CONTACTS = "/api/v1/audience/contacts";

    @Autowired
    private ExportRunner runner;

    @Autowired
    private ExportService service;

    private String create(String token, String path, Map<String, Object> body) throws Exception {
        return call(withJson(post(path).header("Authorization", token), body), 201)
                .path("data")
                .path("id")
                .asText();
    }

    private String contact(String token, Map<String, Object> fields) throws Exception {
        return create(token, CONTACTS, newContact(fields));
    }

    private JsonNode export(String token, MockHttpServletRequestBuilder request, Map<String, Object> body, int status)
            throws Exception {
        return call(withJson(request.header("Authorization", token), body), status);
    }

    private MockHttpServletResponse file(String token, String id) throws Exception {
        return mvc.perform(get(EXPORTS + "/" + id + "/file").header("Authorization", token))
                .andReturn()
                .getResponse();
    }

    private long outbox(String subjectOrType, String entityId) {
        return jdbc.queryForObject(
                "select count(*) from audience_outbox_event where (event_type = ? or subject = ?)"
                        + " and (cast(? as text) is null or payload->>'entityId' = ?)",
                Long.class,
                subjectOrType,
                subjectOrType,
                entityId,
                entityId);
    }

    @Test
    void exportsAListAsCsvWithTagsListsAndCustomValues() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 8);
        String key = call(
                        withJson(
                                post("/api/v1/audience/fields").header("Authorization", token()),
                                Map.of("label", "Plan " + run, "type", "TEXT")),
                        201)
                .path("data")
                .path("key")
                .asText();
        String list = create(token(), "/api/v1/audience/lists", Map.of("name", "Export " + run));
        String tag = create(token(), "/api/v1/audience/tags", Map.of("name", "vip-" + run, "color", "blue"));
        String ann = contact(
                token(),
                Map.of(
                        "email",
                        email("ann"),
                        "firstName",
                        "=HYPERLINK(\"x\")",
                        "lastName",
                        "Lee, Jr",
                        "custom",
                        Map.of(key, "Gold")));
        String bo = contact(token(), Map.of("email", email("bo"), "firstName", "Bo"));
        contact(token(), Map.of("email", email("not-on-list")));
        call(
                withJson(
                        post("/api/v1/audience/lists/" + list + "/contacts").header("Authorization", token()),
                        Map.of("contactIds", List.of(ann, bo))),
                200);
        call(
                withJson(
                        put(CONTACTS + "/" + ann + "/tags").header("Authorization", token()),
                        Map.of("tagIds", List.of(tag))),
                200);

        Map<String, Object> body = Map.of(
                "format",
                "CSV",
                "columns",
                List.of("email", "firstName", "lastName", "tags", "lists", "custom:" + key));
        JsonNode done = export(token(), post(EXPORTS).param("filter", "listId:eq:" + list), body, 201)
                .path("data");
        assertThat(done.path("status").asText())
                .as("small exports are written at once")
                .isEqualTo("DONE");
        assertThat(done.path("totalRows").asInt()).isEqualTo(2);
        assertThat(done.path("description").asText()).isEqualTo("List: Export " + run);
        assertThat(done.path("downloadable").asBoolean()).isTrue();
        assertThat(done.path("expiresAt").asText()).isNotEmpty();
        String id = done.path("id").asText();

        MockHttpServletResponse response = file(token(), id);
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader("Content-Disposition")).contains(".csv");
        String csv = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).startsWith("﻿Email,First name,Last name,Tags,Lists,Plan " + run + "\r\n");
        assertThat(csv).contains(",\"'=HYPERLINK(\"\"x\"\")\",\"Lee, Jr\",vip-" + run + ",Export " + run + ",Gold\r\n");
        assertThat(csv).contains(",Bo,,,Export " + run + ",\r\n");
        assertThat(csv).doesNotContain("not-on-list");

        assertThat(outbox("audit.entity.changed.v1", id))
                .as("the export and the download")
                .isEqualTo(2);
        assertThat(jdbc.queryForObject(
                        "select count(*) from audience_outbox_event where payload->>'entityId' = ?"
                                + " and payload->>'action' in ('EXPORT', 'VIEW')",
                        Long.class,
                        id))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject(
                        "select count(*) from audience_outbox_event where subject like 'notification/%'"
                                + " and payload->>'link' like ?",
                        Long.class, "%" + id))
                .as("no notification for an export the person waited for")
                .isZero();
    }

    @Test
    void exportsChosenContactsAsExcel() throws Exception {
        String a = email("xl");
        String chosen = contact(token(), Map.of("email", a, "firstName", "Xena", "phone", "+15550001111"));
        contact(token(), Map.of("email", email("other")));
        JsonNode done = export(
                        token(),
                        post(EXPORTS),
                        Map.of(
                                "format",
                                "XLSX",
                                "columns",
                                List.of("email", "firstName", "phone", "status"),
                                "contactIds",
                                List.of(chosen)),
                        201)
                .path("data");
        assertThat(done.path("description").asText()).isEqualTo("1 chosen contact");
        MockHttpServletResponse response = file(token(), done.path("id").asText());
        assertThat(response.getContentType()).contains("spreadsheetml");
        List<List<String>> rows = new ArrayList<>();
        try (ReadableWorkbook book = new ReadableWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            book.getFirstSheet().openStream().forEach((Row r) -> {
                List<String> cells = new ArrayList<>();
                r.forEach(c -> cells.add(c == null ? "" : c.getText()));
                rows.add(cells);
            });
        }
        assertThat(rows)
                .containsExactly(
                        List.of("Email", "First name", "Phone", "Status"),
                        List.of(a, "Xena", "+15550001111", "SUBSCRIBED"));
    }

    @Test
    void writesLargeExportsInTheBackgroundAndNotifies() throws Exception {
        String marker = "bulkco" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update(
                "insert into contact (id, email, company, status, status_changed_at, source, owner_name, created_at,"
                        + " created_by, updated_at, updated_by, version) select audience_uuid_v7(), 'bulk-' || n || '-'"
                        + " || ? || '@example.com', ?, 'SUBSCRIBED', now(), 'IMPORT', 'Mia Manager', now(), ?, now(),"
                        + " ?, 0 from generate_series(1, 1500) n",
                marker,
                marker,
                manager.userId(),
                manager.userId());
        JsonNode queued = export(
                        token(),
                        post(EXPORTS).param("q", marker),
                        Map.of("format", "CSV", "columns", List.of("email", "company")),
                        201)
                .path("data");
        assertThat(queued.path("status").asText()).isEqualTo("QUEUED");
        assertThat(queued.path("totalRows").asInt()).isEqualTo(1500);
        assertThat(queued.path("description").asText()).isEqualTo("Filtered contacts");
        String id = queued.path("id").asText();
        assertThat(file(token(), id).getStatus()).isEqualTo(409);

        while (runner.runNext()) {
            // every waiting export
        }
        JsonNode done = call(get(EXPORTS + "/" + id).header("Authorization", token()), 200)
                .path("data");
        assertThat(done.path("status").asText()).isEqualTo("DONE");
        assertThat(done.path("writtenRows").asInt()).isEqualTo(1500);
        String csv = file(token(), id).getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv.split("\r\n")).hasSize(1501);
        assertThat(jdbc.queryForObject(
                        "select count(*) from audience_outbox_event where subject = ? and payload->>'link' = ?",
                        Long.class,
                        "notification/" + ExportRunner.READY,
                        "/contacts/imports?export=" + id))
                .isEqualTo(1);
    }

    @Test
    void refusesBadRequests() throws Exception {
        Map<String, Object> ok = new HashMap<>(Map.of("format", "CSV", "columns", List.of("email")));
        Map<String, Object> unknown = new HashMap<>(ok);
        unknown.put("columns", List.of("email", "password"));
        assertThat(export(token(), post(EXPORTS), unknown, 422)
                        .path("error")
                        .path("code")
                        .asText())
                .isEqualTo("UNKNOWN_COLUMN");
        Map<String, Object> pdf = new HashMap<>(ok);
        pdf.put("format", "PDF");
        export(token(), post(EXPORTS), pdf, 422);
        assertThat(export(token(), post(EXPORTS).param("q", "nobody-" + UUID.randomUUID()), ok, 422)
                        .path("error")
                        .path("code")
                        .asText())
                .isEqualTo("NOTHING_TO_EXPORT");
        export(token(), post(EXPORTS).param("filter", "password:eq:x"), ok, 400);

        export(TestJwt.user().perms("audience.contact.view").bearer(), post(EXPORTS), ok, 403);
        export(TestJwt.user().perms("audience.contact.export").bearer(), post(EXPORTS), ok, 403);
    }

    @Test
    void ownScopeExportsOnlyOwnContactsAndSeesOnlyOwnExports() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 8);
        contact(token(), Map.of("email", email("theirs"), "company", "Scope " + run));
        String others = export(
                        token(),
                        post(EXPORTS).param("q", "Scope " + run),
                        Map.of("format", "CSV", "columns", List.of("email")),
                        201)
                .path("data")
                .path("id")
                .asText();

        TestJwt.Builder own = TestJwt.user()
                .name("Olga Own")
                .perms("audience.contact.view", "audience.contact.create", "audience.contact.export")
                .scopes("audience.contact.view@OWN", "audience.contact.create@OWN", "audience.contact.export@OWN");
        String mine = email("mine");
        contact(own.bearer(), Map.of("email", mine, "company", "Scope " + run));
        JsonNode done = export(
                        own.bearer(),
                        post(EXPORTS).param("q", "Scope " + run),
                        Map.of("format", "CSV", "columns", List.of("email")),
                        201)
                .path("data");
        assertThat(done.path("totalRows").asInt()).isEqualTo(1);
        String csv = file(own.bearer(), done.path("id").asText()).getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).contains(mine).doesNotContain("theirs");

        call(get(EXPORTS + "/" + others).header("Authorization", own.bearer()), 404);
        JsonNode list = call(get(EXPORTS).header("Authorization", own.bearer()), 200);
        List<String> ids = new ArrayList<>();
        list.path("data").forEach(e -> ids.add(e.path("id").asText()));
        assertThat(ids).containsExactly(done.path("id").asText());
    }

    @Test
    void removesFilesAfterSevenDays() throws Exception {
        String old = contact(token(), Map.of("email", email("old")));
        String id = export(
                        token(),
                        post(EXPORTS),
                        Map.of("format", "CSV", "columns", List.of("email"), "contactIds", List.of(old)),
                        201)
                .path("data")
                .path("id")
                .asText();
        String key = jdbc.queryForObject("select file_key from contact_export where id = ?::uuid", String.class, id);
        assertThat(key).isNotNull();
        jdbc.update("update contact_export set expires_at = now() - interval '1 minute' where id = ?::uuid", id);
        assertThat(service.removeExpired()).isGreaterThanOrEqualTo(1);
        JsonNode e = call(get(EXPORTS + "/" + id).header("Authorization", token()), 200)
                .path("data");
        assertThat(e.path("status").asText()).isEqualTo("EXPIRED");
        assertThat(e.path("downloadable").asBoolean()).isFalse();
        MockHttpServletResponse gone = file(token(), id);
        assertThat(gone.getStatus()).isEqualTo(409);
        assertThat(gone.getContentAsString()).contains("EXPORT_EXPIRED");
    }
}
