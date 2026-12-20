package com.mailpilot.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.test.db.MailPilotIntegrationTest;
import com.mailpilot.common.test.security.TestJwt;
import com.mailpilot.common.test.security.TestJwtConfiguration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Email templates against real PostgreSQL: builder and code templates, saving, versions, copies, permissions. */
@MailPilotIntegrationTest(
        properties = {
            "mailpilot.test.database=mailpilot_content_test",
            "mailpilot.events.dispatcher-enabled=false",
            "mailpilot.content.purge-enabled=false",
            "mailpilot.storage.root=target/test-storage",
            "mailpilot.storage.type=local",
            "mailpilot.content.media.public-url=https://mail.example.com",
            "spring.flyway.clean-disabled=false",
        })
@AutoConfigureMockMvc
@Import({TestJwtConfiguration.class, MediaIntegrationTest.CleanDatabase.class})
class TemplateIntegrationTest {

    private static final String BASE = "/api/v1/content/templates";
    private static final String PROJECT = "{\"pages\":[{\"component\":\"<mjml><mj-body></mj-body></mjml>\"}]}";
    private static final String MJML = "<mjml><mj-body><mj-section><mj-column><mj-text>Hi</mj-text>"
            + "</mj-column></mj-section></mj-body></mjml>";
    private static final String HTML = "<!doctype html><html><body><p>Hi</p></body></html>";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    private final String designer = TestJwt.user()
            .name("Dee Designer")
            .perms("design.template.view", "design.template.create", "design.template.update", "design.template.delete")
            .bearer();

    private JsonNode call(MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus())
                .as(result.getResponse().getContentAsString())
                .isEqualTo(expectedStatus);
        String body = result.getResponse().getContentAsString();
        return body.isEmpty() ? null : json.readTree(body);
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder r, Object body) throws Exception {
        return r.header("Authorization", designer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body));
    }

    private JsonNode save(String id, long version, String project, String html, boolean checkpoint, int status)
            throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("version", version);
        body.put("project", project);
        body.put("mjml", MJML);
        body.put("html", html);
        body.put("checkpoint", checkpoint);
        return call(as(put(BASE + "/" + id + "/content"), body), status);
    }

    private static String code(JsonNode error) {
        return error.path("error").path("code").asText();
    }

    @Test
    void builderTemplatesSaveAndKeepVersions() throws Exception {
        JsonNode created =
                call(as(post(BASE), Map.of("editor", "BUILDER")), 201).path("data");
        String id = created.path("template").path("id").asText();
        assertThat(created.path("template").path("name").asText()).isEqualTo("Untitled template");
        assertThat(created.path("project").isNull()).isTrue();
        long version = created.path("template").path("version").asLong();

        // saving while editing: no new version within ten minutes of the last
        JsonNode saved = save(id, version, PROJECT, HTML, false, 200).path("data");
        assertThat(saved.path("revision").isNull()).isTrue();
        assertThat(saved.path("htmlBytes").asInt()).isEqualTo(HTML.length());
        version = saved.path("version").asLong();
        JsonNode loaded = call(get(BASE + "/" + id).header("Authorization", designer), 200)
                .path("data");
        assertThat(loaded.path("project").asText()).isEqualTo(PROJECT);
        assertThat(loaded.path("mjml").asText()).isEqualTo(MJML);
        assertThat(loaded.path("html").asText()).isEqualTo(HTML);

        // stale version, scripts and broken builder data are refused
        assertThat(code(save(id, version - 1, PROJECT, HTML, false, 409))).isEqualTo("VERSION_CONFLICT");
        assertThat(code(save(id, version, PROJECT, "<p>x</p><SCRIPT>alert(1)</SCRIPT>", false, 422)))
                .isEqualTo("SCRIPT_NOT_ALLOWED");
        assertThat(code(save(id, version, PROJECT, "<a href=\" javascript:alert(1)\">x</a>", false, 422)))
                .isEqualTo("SCRIPT_NOT_ALLOWED");
        assertThat(code(save(id, version, "{not json", HTML, false, 422))).isEqualTo("INVALID_PROJECT");

        // the Save button keeps a version; so does editing ten minutes after the last one
        JsonNode checkpoint = save(id, version, PROJECT, HTML, true, 200).path("data");
        assertThat(checkpoint.path("revision").asInt()).isEqualTo(2);
        version = checkpoint.path("version").asLong();
        jdbc.update(
                "update email_template_revision set saved_at = now() - interval '11 minutes' where template_id = cast(? as uuid)",
                id);
        JsonNode later = save(id, version, PROJECT, HTML.replace("Hi", "Hello"), false, 200)
                .path("data");
        assertThat(later.path("revision").asInt()).isEqualTo(3);
        version = later.path("version").asLong();

        JsonNode revisions = call(get(BASE + "/" + id + "/revisions").header("Authorization", designer), 200)
                .path("data");
        assertThat(revisions.size()).isEqualTo(3);
        assertThat(revisions.path(0).path("number").asInt()).isEqualTo(3);
        assertThat(revisions.path(0).path("savedByName").asText()).isEqualTo("Dee Designer");
        String second = revisions.path(1).path("id").asText();
        JsonNode secondHtml = call(get(BASE + "/" + id + "/revisions/" + second).header("Authorization", designer), 200)
                .path("data");
        assertThat(secondHtml.path("html").asText()).isEqualTo(HTML);

        // restoring puts the version back and keeps one for it
        JsonNode restored = call(
                        as(post(BASE + "/" + id + "/revisions/" + second + "/restore"), Map.of("version", version)),
                        200)
                .path("data");
        assertThat(restored.path("html").asText()).isEqualTo(HTML);
        assertThat(call(get(BASE + "/" + id + "/revisions").header("Authorization", designer), 200)
                        .path("data")
                        .size())
                .isEqualTo(4);
    }

    @Test
    void codeTemplatesListCopyRenameAndDelete() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        JsonNode created = call(as(post(BASE), Map.of("editor", "CODE", "name", "Own " + run, "html", HTML)), 201)
                .path("data");
        String id = created.path("template").path("id").asText();
        assertThat(created.path("template").path("editor").asText()).isEqualTo("CODE");
        assertThat(created.path("html").asText()).isEqualTo(HTML);
        assertThat(code(call(as(post(BASE), Map.of("editor", "CODE", "html", "<script>x</script>")), 422)))
                .isEqualTo("SCRIPT_NOT_ALLOWED");
        assertThat(code(call(as(post(BASE), Map.of("editor", "OTHER")), 422))).isEqualTo("INVALID_EDITOR");

        // a code template never takes builder data
        JsonNode saved = save(id, created.path("template").path("version").asLong(), PROJECT, HTML, false, 200)
                .path("data");
        JsonNode loaded = call(get(BASE + "/" + id).header("Authorization", designer), 200)
                .path("data");
        assertThat(loaded.path("project").isNull()).isTrue();
        assertThat(loaded.path("mjml").isNull()).isTrue();

        JsonNode list = call(get(BASE + "?q=" + run + "&filter=editor:eq:CODE").header("Authorization", designer), 200)
                .path("data");
        assertThat(list.size()).isEqualTo(1);
        assertThat(list.path(0).has("html")).as("lists carry no content").isFalse();
        // thumbnails and previews read only the HTML
        JsonNode onlyHtml = call(get(BASE + "/" + id + "/html").header("Authorization", designer), 200)
                .path("data");
        assertThat(onlyHtml.path("html").asText()).isEqualTo(HTML);
        assertThat(onlyHtml.has("project")).isFalse();
        call(get(BASE + "?filter=editor:eq:PDF").header("Authorization", designer), 400);

        JsonNode copy = call(as(post(BASE + "/" + id + "/copy"), Map.of()), 201).path("data");
        assertThat(copy.path("template").path("name").asText()).isEqualTo("Copy of Own " + run);
        assertThat(copy.path("html").asText()).isEqualTo(HTML);

        JsonNode renamed = call(
                        as(
                                put(BASE + "/" + id),
                                Map.of("version", saved.path("version").asLong(), "name", "Welcome " + run)),
                        200)
                .path("data");
        assertThat(renamed.path("name").asText()).isEqualTo("Welcome " + run);
        assertThat(code(call(
                        as(
                                put(BASE + "/" + id),
                                Map.of("version", renamed.path("version").asLong(), "name", " ")),
                        422)))
                .isEqualTo("NAME_REQUIRED");

        call(delete(BASE + "/" + id).header("Authorization", designer), 204);
        call(get(BASE + "/" + id).header("Authorization", designer), 404);
        assertThat(jdbc.queryForObject(
                        "select count(*) from email_template_revision where template_id = cast(? as uuid)",
                        Integer.class,
                        id))
                .isZero();
    }

    @Test
    void permissions() throws Exception {
        String viewer = TestJwt.user().perms("design.template.view").bearer();
        call(get(BASE).header("Authorization", viewer), 200);
        call(
                post(BASE)
                        .header("Authorization", viewer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"editor\":\"BUILDER\"}"),
                403);
        String id = call(as(post(BASE), Map.of("editor", "BUILDER")), 201)
                .path("data")
                .path("template")
                .path("id")
                .asText();
        call(get(BASE + "/" + id).header("Authorization", viewer), 200);
        call(
                put(BASE + "/" + id + "/content")
                        .header("Authorization", viewer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":0,\"html\":\"\"}"),
                403);
        call(delete(BASE + "/" + id).header("Authorization", viewer), 403);
        call(get(BASE), 401);
    }

    @Test
    void sectionsAreSavedRenamedAndDeleted() throws Exception {
        String sections = "/api/v1/content/sections";
        String row =
                "<mj-section><mj-column><mj-text>Footer " + UUID.randomUUID() + "</mj-text></mj-column></mj-section>";
        JsonNode saved = call(as(post(sections), Map.of("name", "  Our   footer ", "mjml", row)), 201)
                .path("data");
        String id = saved.path("id").asText();
        assertThat(saved.path("name").asText()).isEqualTo("Our footer");
        assertThat(saved.path("ownerName").asText()).isEqualTo("Dee Designer");

        assertThat(code(call(as(post(sections), Map.of("name", "Two", "mjml", "<mj-text>x</mj-text>")), 422)))
                .as("only whole rows")
                .isEqualTo("INVALID_SECTION");
        assertThat(code(call(
                        as(
                                post(sections),
                                Map.of(
                                        "name",
                                        "Bad",
                                        "mjml",
                                        "<mj-section><mj-column><mj-raw><script>x</script></mj-raw></mj-column></mj-section>")),
                        422)))
                .isEqualTo("SCRIPT_NOT_ALLOWED");
        assertThat(code(call(as(post(sections), Map.of("name", " ", "mjml", row)), 422)))
                .isEqualTo("NAME_REQUIRED");

        JsonNode list =
                call(get(sections).header("Authorization", designer), 200).path("data");
        assertThat(list.findValuesAsText("id")).contains(id);

        JsonNode renamed = call(
                        as(
                                put(sections + "/" + id),
                                Map.of("version", saved.path("version").asLong(), "name", "Footer")),
                        200)
                .path("data");
        assertThat(renamed.path("name").asText()).isEqualTo("Footer");
        call(as(put(sections + "/" + id), Map.of("version", 99, "name", "Late")), 409);

        String viewer = TestJwt.user().perms("design.template.view").bearer();
        call(get(sections).header("Authorization", viewer), 200);
        call(
                post(sections)
                        .header("Authorization", viewer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "x", "mjml", row))),
                403);
        call(delete(sections + "/" + id).header("Authorization", viewer), 403);
        call(delete(sections + "/" + id).header("Authorization", designer), 204);
        call(delete(sections + "/" + id).header("Authorization", designer), 404);
    }

    private MockHttpServletRequestBuilder by(String token, MockHttpServletRequestBuilder r, Object body)
            throws Exception {
        return r.header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body));
    }

    private static final String[] ALL_PERMS = {
        "design.template.view", "design.template.create", "design.template.update", "design.template.delete"
    };

    @Test
    void categoriesSharingAndFavorites() throws Exception {
        String cats = "/api/v1/content/template-categories";
        String run = UUID.randomUUID().toString().substring(0, 6);
        UUID meId = UUID.randomUUID();
        String me = TestJwt.user().user(meId).name("Mia Maker").perms(ALL_PERMS).bearer();
        // Oli holds the template permissions on their own records only (OWN), like a Manager
        String other = TestJwt.user()
                .name("Oli Other")
                .perms(ALL_PERMS)
                .scopes(Arrays.stream(ALL_PERMS).map(p -> p + "@OWN").toArray(String[]::new))
                .bearer();
        String admin = TestJwt.user().roles("SUPER_ADMIN").perms(ALL_PERMS).bearer();
        String viewer = TestJwt.user().perms("design.template.view").bearer();

        // categories: a flat shared list, names unique (case ignored)
        JsonNode promo = call(by(me, post(cats), Map.of("name", "  Promo " + run + " ")), 201)
                .path("data");
        String promoId = promo.path("id").asText();
        assertThat(promo.path("name").asText()).isEqualTo("Promo " + run);
        assertThat(code(call(by(other, post(cats), Map.of("name", "promo " + run)), 422)))
                .isEqualTo("CATEGORY_NAME_TAKEN");
        call(by(viewer, post(cats), Map.of("name", "Nope " + run)), 403);
        JsonNode renamedCat = call(
                        by(
                                other,
                                put(cats + "/" + promoId),
                                Map.of("version", promo.path("version").asLong(), "name", "Sales " + run)),
                        200)
                .path("data");
        assertThat(renamedCat.path("name").asText()).isEqualTo("Sales " + run);

        // a starter design: builder MJML and its HTML, filed in a category
        Map<String, Object> starter = new HashMap<>();
        starter.put("editor", "BUILDER");
        starter.put("name", "Starter " + run);
        starter.put("mjml", MJML);
        starter.put("html", HTML);
        starter.put("categoryId", promoId);
        JsonNode created = call(by(me, post(BASE), starter), 201).path("data");
        String id = created.path("template").path("id").asText();
        long version = created.path("template").path("version").asLong();
        assertThat(created.path("mjml").asText()).isEqualTo(MJML);
        assertThat(created.path("project").isNull()).isTrue();
        assertThat(created.path("template").path("categoryName").asText()).isEqualTo("Sales " + run);
        // new templates are private ("Only me") until their maker shares them
        assertThat(created.path("template").path("shared").asBoolean()).isFalse();
        call(get(BASE + "/" + id).header("Authorization", other), 404);
        call(by(me, put(BASE + "/" + id + "/sharing"), Map.of("shared", true)), 200);
        starter.put("mjml", "<mjml><mj-body><mj-raw><script>x</script></mj-raw></mj-body></mjml>");
        assertThat(code(call(by(me, post(BASE), starter), 422))).isEqualTo("SCRIPT_NOT_ALLOWED");
        starter.put("mjml", MJML);
        starter.put("categoryId", UUID.randomUUID().toString());
        assertThat(code(call(by(me, post(BASE), starter), 422))).isEqualTo("CATEGORY_NOT_FOUND");

        // filters by category
        String q = BASE + "?q=" + run;
        assertThat(call(get(q + "&filter=category:eq:" + promoId).header("Authorization", other), 200)
                        .path("data")
                        .size())
                .isEqualTo(1);
        assertThat(call(get(q + "&filter=category:eq:none").header("Authorization", other), 200)
                        .path("data")
                        .size())
                .isZero();
        call(get(q + "&filter=category:eq:abc").header("Authorization", other), 400);
        call(get(q + "&filter=scope:eq:everything").header("Authorization", other), 400);

        // only its maker (or someone holding ALL scope) files it; a shared template is not others' to change
        assertThat(code(call(by(other, put(BASE + "/" + id + "/category"), new HashMap<>(Map.of())), 403)))
                .isEqualTo("TEMPLATE_NOT_YOURS");
        // moving it and changing who sees it leave the version the builder saves with alone
        JsonNode moved = call(by(me, put(BASE + "/" + id + "/category"), new HashMap<>(Map.of())), 200)
                .path("data");
        assertThat(moved.path("categoryId").isNull()).isTrue();
        assertThat(moved.path("version").asLong()).isEqualTo(version);
        call(by(admin, put(BASE + "/" + id + "/category"), Map.of("categoryId", promoId)), 200);
        assertThat(code(call(by(other, put(BASE + "/" + id + "/sharing"), Map.of("shared", false)), 403)))
                .isEqualTo("TEMPLATE_NOT_YOURS");
        JsonNode privateOne = call(by(me, put(BASE + "/" + id + "/sharing"), Map.of("shared", false)), 200)
                .path("data");
        assertThat(privateOne.path("shared").asBoolean()).isFalse();
        assertThat(privateOne.path("version").asLong()).isEqualTo(version);
        // to anyone else on their own records it does not exist
        call(
                by(
                        other,
                        put(BASE + "/" + id + "/content"),
                        Map.of("version", version, "project", PROJECT, "mjml", MJML, "html", HTML)),
                404);
        call(get(BASE + "/" + id).header("Authorization", other), 404);
        call(get(BASE + "/" + id + "/html").header("Authorization", other), 404);
        call(by(other, post(BASE + "/" + id + "/copy"), Map.of()), 404);
        assertThat(call(get(q).header("Authorization", other), 200).path("data").size())
                .isZero();
        assertThat(call(get(cats).header("Authorization", other), 200)
                        .path("data")
                        .toString())
                .contains("\"templates\":0");
        // its maker and a Super Admin still see it, and the maker's autosave still works
        assertThat(call(get(q).header("Authorization", admin), 200).path("data").size())
                .isEqualTo(1);
        call(get(BASE + "/" + id).header("Authorization", me), 200);
        JsonNode autosaved = call(
                        by(
                                me,
                                put(BASE + "/" + id + "/content"),
                                Map.of("version", version, "project", PROJECT, "mjml", MJML, "html", HTML)),
                        200)
                .path("data");
        assertThat(autosaved.path("version").asLong()).isEqualTo(version + 1);
        call(by(admin, put(BASE + "/" + id + "/sharing"), Map.of("shared", true)), 200);

        // a copy keeps the category, belongs to whoever copied it and starts private
        JsonNode copy = call(by(other, post(BASE + "/" + id + "/copy"), Map.of()), 201)
                .path("data")
                .path("template");
        assertThat(copy.path("categoryId").asText()).isEqualTo(promoId);
        assertThat(copy.path("ownerName").asText()).isEqualTo("Oli Other");
        assertThat(copy.path("shared").asBoolean()).isFalse();

        // scopes, and stars (each person's own) sorted first
        assertThat(call(get(q + "&filter=scope:eq:mine").header("Authorization", other), 200)
                        .path("data")
                        .path(0)
                        .path("id")
                        .asText())
                .isEqualTo(copy.path("id").asText());
        assertThat(call(get(q + "&filter=scope:eq:shared").header("Authorization", other), 200)
                        .path("data")
                        .path(0)
                        .path("id")
                        .asText())
                .isEqualTo(id);
        assertThat(call(get(q + "&filter=scope:eq:favorites").header("Authorization", other), 200)
                        .path("data")
                        .size())
                .isZero();
        // newest first by default, so the copy leads until the original is starred
        assertThat(call(get(q + "&sort=createdAt,desc").header("Authorization", other), 200)
                        .path("data")
                        .path(0)
                        .path("id")
                        .asText())
                .isEqualTo(copy.path("id").asText());
        JsonNode starred = call(by(viewer, put(BASE + "/" + id + "/favorite"), Map.of()), 200)
                .path("data");
        assertThat(starred.path("favorite").asBoolean()).isTrue();
        call(by(viewer, put(BASE + "/" + id + "/favorite"), Map.of()), 200);
        JsonNode viewerList = call(get(q + "&sort=createdAt,desc").header("Authorization", viewer), 200);
        assertThat(viewerList.path("data").path(0).path("id").asText()).isEqualTo(id);
        assertThat(viewerList.path("data").path(0).path("favorite").asBoolean()).isTrue();
        assertThat(viewerList.path("data").size()).isEqualTo(2);
        assertThat(call(get(q + "&filter=scope:eq:favorites").header("Authorization", viewer), 200)
                        .path("data")
                        .size())
                .isEqualTo(1);
        assertThat(call(get(q + "&sort=createdAt,desc").header("Authorization", other), 200)
                        .path("data")
                        .path(0)
                        .path("favorite")
                        .asBoolean())
                .as("stars are personal")
                .isFalse();
        JsonNode unstarred = call(by(viewer, delete(BASE + "/" + id + "/favorite"), Map.of()), 200)
                .path("data");
        assertThat(unstarred.path("favorite").asBoolean()).isFalse();

        // deleting a category keeps its templates, without a category
        call(by(viewer, delete(cats + "/" + promoId), Map.of()), 403);
        call(delete(cats + "/" + promoId).header("Authorization", me), 204);
        JsonNode after = call(get(BASE + "/" + id).header("Authorization", me), 200)
                .path("data")
                .path("template");
        assertThat(after.path("categoryId").isNull()).isTrue();
        assertThat(call(get(q + "&filter=category:eq:none").header("Authorization", me), 200)
                        .path("data")
                        .size())
                .isEqualTo(2);
        call(get(cats), 401);
    }

    @Test
    void campaignEmailsStayOutOfTheTemplateList() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        UUID campaign = UUID.randomUUID();
        Map<String, Object> body = new HashMap<>();
        body.put("editor", "BUILDER");
        body.put("name", "Launch " + run);
        body.put("mjml", MJML);
        body.put("html", HTML);
        body.put("campaignId", campaign.toString());
        JsonNode email = call(as(post(BASE), body), 201).path("data").path("template");
        String id = email.path("id").asText();
        assertThat(email.path("campaignId").asText()).isEqualTo(campaign.toString());
        // it opens and saves like any template, but is not listed
        call(get(BASE + "/" + id).header("Authorization", designer), 200);
        assertThat(call(get(BASE + "?q=" + run).header("Authorization", designer), 200)
                        .path("data")
                        .size())
                .isZero();

        // a copy for another campaign keeps the name; "Save as template" makes a listed template
        UUID other = UUID.randomUUID();
        JsonNode forOther = call(
                        as(
                                post(BASE + "/" + id + "/copy"),
                                Map.of("campaignId", other.toString(), "name", "Launch " + run)),
                        201)
                .path("data")
                .path("template");
        assertThat(forOther.path("campaignId").asText()).isEqualTo(other.toString());
        assertThat(forOther.path("name").asText()).isEqualTo("Launch " + run);
        JsonNode saved = call(as(post(BASE + "/" + id + "/copy"), Map.of("name", "Saved " + run)), 201)
                .path("data")
                .path("template");
        assertThat(saved.path("campaignId").isNull()).isTrue();
        JsonNode listed = call(get(BASE + "?q=" + run).header("Authorization", designer), 200)
                .path("data");
        assertThat(listed.size()).isEqualTo(1);
        assertThat(listed.path(0).path("name").asText()).isEqualTo("Saved " + run);
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.mailpilot.content.template.application.CampaignEmails campaignEmails;

    @Test
    void campaignEmailsAreHandedOverWhenSent() throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("editor", "CODE");
        body.put("name", "Handed over");
        body.put("html", HTML);
        body.put("campaignId", UUID.randomUUID().toString());
        String id = call(as(post(BASE), body), 201)
                .path("data")
                .path("template")
                .path("id")
                .asText();
        UUID sendId = UUID.randomUUID();
        UUID campaignId = UUID.randomUUID();
        campaignEmails.handOver(new com.mailpilot.content.template.application.CampaignEmails.SendRequested(
                sendId, campaignId, UUID.fromString(id)));
        UUID missing = UUID.randomUUID();
        campaignEmails.handOver(new com.mailpilot.content.template.application.CampaignEmails.SendRequested(
                missing, campaignId, UUID.randomUUID()));
        java.util.List<String> payloads = jdbc.queryForList(
                "select payload::text from content_outbox_event where event_type = 'content.campaign-email.ready.v1'",
                String.class);
        JsonNode ready = null;
        JsonNode gone = null;
        for (String p : payloads) {
            JsonNode n = json.readTree(p);
            if (n.path("sendId").asText().equals(sendId.toString())) {
                ready = n;
            } else if (n.path("sendId").asText().equals(missing.toString())) {
                gone = n;
            }
        }
        assertThat(ready).isNotNull();
        assertThat(ready.path("found").asBoolean()).isTrue();
        assertThat(ready.path("html").asText()).isEqualTo(HTML);
        assertThat(gone).isNotNull();
        assertThat(gone.path("found").asBoolean()).isFalse();
    }
}
