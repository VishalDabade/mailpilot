package com.mailpilot.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.storage.FileStorage;
import com.mailpilot.common.test.db.MailPilotIntegrationTest;
import com.mailpilot.common.test.security.TestJwt;
import com.mailpilot.common.test.security.TestJwtConfiguration;
import com.mailpilot.content.media.application.MediaService;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The media library against real PostgreSQL and a test storage folder: upload checks by content, signed
 * public links, thumbnails, resizing, editing, delete, restore and purge, and permissions.
 */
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
class MediaIntegrationTest {

    private static final String BASE = "/api/v1/content/media";

    /** Empties the test database once per run. */
    @TestConfiguration(proxyBeanMethods = false)
    static class CleanDatabase {
        @Bean
        FlywayMigrationStrategy cleanThenMigrate() {
            return (Flyway flyway) -> {
                flyway.clean();
                flyway.migrate();
            };
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MediaService media;

    @Autowired
    private FileStorage storage;

    private final TestJwt.Builder designer = TestJwt.user()
            .name("Dee Designer")
            .perms("design.media.view", "design.media.create", "design.media.update", "design.media.delete");

    private String token() {
        return designer.bearer();
    }

    private JsonNode call(MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus())
                .as(result.getResponse().getContentAsString())
                .isEqualTo(expectedStatus);
        String body = result.getResponse().getContentAsString();
        return body.isEmpty() || !body.startsWith("{") ? null : json.readTree(body);
    }

    private static byte[] image(String format, int width, int height) throws Exception {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(0x25, 0x7d, 0xe0));
        g.fillRect(0, 0, width, height);
        g.setColor(Color.WHITE);
        g.fillOval(width / 4, height / 4, width / 2, height / 2);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThat(ImageIO.write(img, format, out)).isTrue();
        return out.toByteArray();
    }

    /** The header of an extended WebP, 1200 x 800: enough for the library, which only measures WebP. */
    private static byte[] webp() {
        byte[] b = new byte[40];
        System.arraycopy("RIFF".getBytes(StandardCharsets.US_ASCII), 0, b, 0, 4);
        System.arraycopy("WEBPVP8X".getBytes(StandardCharsets.US_ASCII), 0, b, 8, 8);
        b[16] = 10;
        int w = 1200 - 1;
        int h = 800 - 1;
        b[24] = (byte) w;
        b[25] = (byte) (w >> 8);
        b[27] = (byte) h;
        b[28] = (byte) (h >> 8);
        return b;
    }

    private JsonNode upload(String token, MockMultipartFile... files) throws Exception {
        var request = multipart(BASE);
        for (MockMultipartFile f : files) {
            request.file(f);
        }
        return call(request.header("Authorization", token), 200).path("data");
    }

    private static MockMultipartFile file(String name, byte[] bytes) {
        return new MockMultipartFile("files", name, "application/octet-stream", bytes);
    }

    /** The path of a public link, as the gateway passes it on. */
    private static String path(String url) {
        return URI.create(url).getPath();
    }

    @Test
    void uploadsChecksByContentAndServesSignedLinks() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        JsonNode result = upload(
                token(),
                file("banner-" + run + ".png", image("png", 800, 600)),
                file("photo-" + run + ".jpg", image("jpg", 1600, 900)),
                file("hero-" + run + ".webp", webp()),
                file("notes.png", "just text".getBytes(StandardCharsets.UTF_8)),
                file("logo.svg", "<svg xmlns=\"http://www.w3.org/2000/svg\"><script/></svg>".getBytes()));
        assertThat(result.path("uploaded").size()).isEqualTo(3);
        assertThat(result.path("rejected").size()).isEqualTo(2);
        assertThat(result.path("rejected").path(0).path("code").asText()).isEqualTo("UNSUPPORTED_TYPE");

        JsonNode png = result.path("uploaded").path(0);
        assertThat(png.path("contentType").asText()).isEqualTo("image/png");
        assertThat(png.path("width").asInt()).isEqualTo(800);
        assertThat(png.path("height").asInt()).isEqualTo(600);
        assertThat(png.path("resizable").asBoolean()).isTrue();
        assertThat(png.path("url").asText()).startsWith("https://mail.example.com/media/");
        JsonNode webp = result.path("uploaded").path(2);
        assertThat(webp.path("width").asInt()).isEqualTo(1200);
        assertThat(webp.path("resizable").asBoolean()).isFalse();

        // public links load without signing in; a changed signature or variant is 404
        MvcResult loaded = mvc.perform(get(path(png.path("url").asText()))).andReturn();
        assertThat(loaded.getResponse().getStatus()).isEqualTo(200);
        assertThat(loaded.getResponse().getContentType()).isEqualTo("image/png");
        assertThat(loaded.getResponse().getHeader("Cache-Control")).contains("max-age=31536000");
        assertThat(loaded.getResponse().getContentAsByteArray()).isEqualTo(image("png", 800, 600));
        MvcResult thumb = mvc.perform(get(path(png.path("thumbUrl").asText()))).andReturn();
        assertThat(thumb.getResponse().getStatus()).isEqualTo(200);
        BufferedImage small =
                ImageIO.read(new ByteArrayInputStream(thumb.getResponse().getContentAsByteArray()));
        assertThat(small.getWidth()).isEqualTo(400);
        assertThat(small.getHeight()).isEqualTo(300);
        String url = path(png.path("url").asText());
        String[] parts = url.split("/");
        String forged = "/media/" + parts[2] + "/o/" + "A".repeat(22) + "/x.png";
        assertThat(mvc.perform(get(forged)).andReturn().getResponse().getStatus())
                .isEqualTo(404);
        String otherVariant = url.replace("/o/", "/t/");
        assertThat(mvc.perform(get(otherVariant)).andReturn().getResponse().getStatus())
                .isEqualTo(404);
        assertThat(mvc.perform(get(path(webp.path("thumbUrl").asText())))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .as("a WebP thumbnail is the image itself")
                .isEqualTo(200);

        // listing: search, type filter, usage
        JsonNode found = call(get(BASE + "?q=banner-" + run).header("Authorization", token()), 200);
        assertThat(found.path("data").size()).isEqualTo(1);
        JsonNode jpegs = call(get(BASE + "?filter=type:eq:jpg&q=" + run).header("Authorization", token()), 200);
        assertThat(jpegs.path("data").size()).isEqualTo(1);
        call(get(BASE + "?filter=type:eq:bmp").header("Authorization", token()), 400);
        JsonNode usage =
                call(get(BASE + "/usage").header("Authorization", token()), 200).path("data");
        assertThat(usage.path("images").asLong()).isGreaterThanOrEqualTo(3);

        // too many files at once
        MockMultipartFile[] many = new MockMultipartFile[21];
        for (int i = 0; i < many.length; i++) {
            many[i] = file("x" + i + ".png", image("png", 20, 20));
        }
        var tooMany = multipart(BASE);
        for (MockMultipartFile f : many) {
            tooMany.file(f);
        }
        assertThat(call(tooMany.header("Authorization", token()), 422)
                        .path("error")
                        .path("code")
                        .asText())
                .isEqualTo("TOO_MANY_FILES");
    }

    @Test
    void editsResizesDeletesRestoresAndPurges() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        JsonNode result =
                upload(token(), file("Spring sale " + run + ".png", image("png", 800, 600)), file("w.webp", webp()));
        JsonNode png = result.path("uploaded").path(0);
        String id = png.path("id").asText();

        JsonNode edited = call(
                        withJson(
                                put(BASE + "/" + id).header("Authorization", token()),
                                Map.of(
                                        "version",
                                        png.path("version").asLong(),
                                        "name",
                                        "Sale banner " + run,
                                        "altText",
                                        "Spring sale: 20% off")),
                        200)
                .path("data");
        assertThat(edited.path("altText").asText()).isEqualTo("Spring sale: 20% off");
        call(
                withJson(
                        put(BASE + "/" + id).header("Authorization", token()),
                        Map.of("version", png.path("version").asLong(), "name", "Old")),
                409);

        JsonNode copy = call(
                        withJson(
                                post(BASE + "/" + id + "/resize").header("Authorization", token()),
                                Map.of("width", 200)),
                        201)
                .path("data");
        assertThat(copy.path("width").asInt()).isEqualTo(200);
        assertThat(copy.path("height").asInt()).isEqualTo(150);
        assertThat(copy.path("name").asText()).isEqualTo("Sale banner " + run + "-200px.png");
        assertThat(copy.path("altText").asText()).isEqualTo("Spring sale: 20% off");
        assertThat(copy.path("resizedFrom").asText()).isEqualTo(id);
        MvcResult copyFile = mvc.perform(get(path(copy.path("url").asText()))).andReturn();
        assertThat(ImageIO.read(new ByteArrayInputStream(copyFile.getResponse().getContentAsByteArray()))
                        .getWidth())
                .isEqualTo(200);
        assertThat(code(call(
                        withJson(
                                post(BASE + "/" + id + "/resize").header("Authorization", token()),
                                Map.of("width", 800)),
                        422)))
                .isEqualTo("INVALID_WIDTH");
        String webpId = result.path("uploaded").path(1).path("id").asText();
        assertThat(code(call(
                        withJson(
                                post(BASE + "/" + webpId + "/resize").header("Authorization", token()),
                                Map.of("width", 100)),
                        422)))
                .isEqualTo("NOT_RESIZABLE");

        // deleted: out of the library, still loading in sent emails, restorable
        call(delete(BASE + "/" + id).header("Authorization", token()), 204);
        call(get(BASE + "/" + id).header("Authorization", token()), 404);
        assertThat(mvc.perform(get(path(png.path("url").asText())))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isEqualTo(200);
        JsonNode deleted = call(get(BASE + "/deleted").header("Authorization", token()), 200);
        assertThat(deleted.path("data").findValuesAsText("id")).contains(id);
        call(post(BASE + "/" + id + "/restore").header("Authorization", token()), 200);
        call(get(BASE + "/" + id).header("Authorization", token()), 200);

        // removed for good after the keeping time: the record, the files and the link go
        call(delete(BASE + "/" + id).header("Authorization", token()), 204);
        String fileKey =
                jdbc.queryForObject("select file_key from media_asset where id = cast(? as uuid)", String.class, id);
        jdbc.update("update media_asset set deleted_at = now() - interval '31 days' where id = cast(? as uuid)", id);
        assertThat(media.purgeDeleted()).isEqualTo(1);
        assertThat(storage.exists(fileKey)).isFalse();
        assertThat(mvc.perform(get(path(png.path("url").asText())))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isEqualTo(404);
        assertThat(jdbc.queryForObject(
                        "select resized_from from media_asset where id = cast(? as uuid)",
                        UUID.class,
                        copy.path("id").asText()))
                .as("the copy stays")
                .isNull();
    }

    @Test
    void foldersMovePinAndDeleteMovingContentsUp() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        String folders = BASE + "/folders";
        JsonNode top = createFolder("Campaigns " + run, null, 201).path("data");
        String topId = top.path("id").asText();
        assertThat(top.path("depth").asInt()).isEqualTo(1);
        String midId = createFolder("2026", topId, 201).path("data").path("id").asText();
        JsonNode deep = createFolder("Diwali", midId, 201).path("data");
        assertThat(deep.path("depth").asInt()).isEqualTo(3);
        assertThat(code(createFolder("Too deep", deep.path("id").asText(), 422)))
                .isEqualTo("FOLDER_TOO_DEEP");
        assertThat(code(createFolder("campaigns " + run.toUpperCase(), null, 409)))
                .as("names are unique per parent, case ignored")
                .isEqualTo("FOLDER_NAME_TAKEN");
        // the same name under another parent is fine; "2026" also inside "2026" (moves up later)
        createFolder("Diwali", topId, 201);
        String innerSameName =
                createFolder("2026", midId, 201).path("data").path("id").asText();
        assertThat(code(createFolder(" ", null, 422))).isEqualTo("NAME_REQUIRED");

        // upload straight into a folder; resized copies stay in the same folder
        var into = multipart(BASE).file(file("a-" + run + ".png", image("png", 300, 200)));
        into.file(file("b-" + run + ".png", image("png", 300, 200)));
        into.param("folderId", midId);
        JsonNode uploaded =
                call(into.header("Authorization", token()), 200).path("data").path("uploaded");
        String a = uploaded.path(0).path("id").asText();
        String b = uploaded.path(1).path("id").asText();
        assertThat(uploaded.path(0).path("folderId").asText()).isEqualTo(midId);
        JsonNode copy = call(
                        withJson(
                                post(BASE + "/" + a + "/resize").header("Authorization", token()),
                                Map.of("width", 100)),
                        201)
                .path("data");
        assertThat(copy.path("folderId").asText()).isEqualTo(midId);
        JsonNode inMid = call(get(BASE + "?filter=folder:eq:" + midId).header("Authorization", token()), 200);
        assertThat(inMid.path("data").size()).isEqualTo(3);
        call(get(BASE + "?filter=folder:eq:nope").header("Authorization", token()), 400);

        // move: links stay the same; "none" lists images in no folder
        String linkBefore = uploaded.path(1).path("url").asText();
        JsonNode moved = call(
                        withJson(
                                post(BASE + "/move").header("Authorization", token()),
                                Map.of("ids", java.util.List.of(b), "folderId", topId)),
                        200)
                .path("data");
        assertThat(moved.path("changed").asInt()).isEqualTo(1);
        JsonNode bNow =
                call(get(BASE + "/" + b).header("Authorization", token()), 200).path("data");
        assertThat(bNow.path("folderId").asText()).isEqualTo(topId);
        assertThat(bNow.path("url").asText()).isEqualTo(linkBefore);
        Map<String, Object> toNone = new java.util.HashMap<>();
        toNone.put("ids", java.util.List.of(copy.path("id").asText()));
        toNone.put("folderId", null);
        call(withJson(post(BASE + "/move").header("Authorization", token()), toNone), 200);
        JsonNode unfiled = call(get(BASE + "?filter=folder:eq:none&q=" + run).header("Authorization", token()), 200);
        assertThat(unfiled.path("data").findValuesAsText("id"))
                .containsExactly(copy.path("id").asText());
        assertThat(code(call(
                        withJson(
                                post(BASE + "/move").header("Authorization", token()),
                                Map.of(
                                        "ids",
                                        java.util.List.of(b),
                                        "folderId",
                                        UUID.randomUUID().toString())),
                        404)))
                .isNotEmpty();

        // pins are each person's own
        call(
                withJson(
                        post(BASE + "/pin").header("Authorization", token()),
                        Map.of("ids", java.util.List.of(a), "pinned", true)),
                200);
        call(put(folders + "/" + topId + "/pin").header("Authorization", token()), 204);
        JsonNode pinned = call(get(BASE + "?filter=pinned:eq:true").header("Authorization", token()), 200);
        assertThat(pinned.path("data").findValuesAsText("id")).containsExactly(a);
        assertThat(pinned.path("data").path(0).path("pinned").asBoolean()).isTrue();
        JsonNode rest = call(
                get(BASE + "?filter=pinned:eq:false&filter=folder:eq:" + midId).header("Authorization", token()), 200);
        assertThat(rest.path("data").findValuesAsText("id")).doesNotContain(a);
        String other = TestJwt.user().perms("design.media.view").bearer();
        assertThat(call(get(BASE + "?filter=pinned:eq:true").header("Authorization", other), 200)
                        .path("data")
                        .size())
                .isZero();
        JsonNode myTree =
                call(get(folders).header("Authorization", token()), 200).path("data");
        JsonNode topView = folder(myTree, topId);
        assertThat(topView.path("pinned").asBoolean()).isTrue();
        assertThat(topView.path("images").asLong()).isEqualTo(1);
        assertThat(folder(call(get(folders).header("Authorization", other), 200).path("data"), topId)
                        .path("pinned")
                        .asBoolean())
                .isFalse();
        call(delete(folders + "/" + topId + "/pin").header("Authorization", token()), 204);

        // rename
        JsonNode mid = folder(myTree, midId);
        JsonNode renamed = call(
                        withJson(
                                put(folders + "/" + midId).header("Authorization", token()),
                                Map.of("version", mid.path("version").asLong(), "name", "Year 2026")),
                        200)
                .path("data");
        assertThat(renamed.path("name").asText()).isEqualTo("Year 2026");

        // delete "Year 2026": its images (a deleted one too) and its folders move up into Campaigns;
        // its inner "2026" keeps that name, "Diwali" clashes with Campaigns' own and becomes "Diwali (2)"
        call(delete(BASE + "/" + a).header("Authorization", token()), 204);
        JsonNode gone = call(delete(folders + "/" + midId).header("Authorization", token()), 200)
                .path("data");
        assertThat(gone.path("images").asInt()).isEqualTo(1);
        assertThat(gone.path("folders").asInt()).isEqualTo(2);
        JsonNode after =
                call(get(folders).header("Authorization", token()), 200).path("data");
        assertThat(folder(after, midId).isMissingNode()).isTrue();
        assertThat(folder(after, innerSameName).path("parentId").asText()).isEqualTo(topId);
        assertThat(folder(after, innerSameName).path("name").asText()).isEqualTo("2026");
        assertThat(folder(after, innerSameName).path("depth").asInt()).isEqualTo(2);
        assertThat(folder(after, deep.path("id").asText()).path("name").asText())
                .isEqualTo("Diwali (2)");
        JsonNode restored = call(post(BASE + "/" + a + "/restore").header("Authorization", token()), 200)
                .path("data");
        assertThat(restored.path("folderId").asText())
                .as("back where its folder's contents went")
                .isEqualTo(topId);

        // bulk delete
        JsonNode bulk = call(
                        withJson(
                                post(BASE + "/delete").header("Authorization", token()),
                                Map.of("ids", java.util.List.of(a, b))),
                        200)
                .path("data");
        assertThat(bulk.path("changed").asInt()).isEqualTo(2);

        // download: a saved file with a safe name
        MvcResult saved = mvc.perform(get(path(linkBefore) + "?download=true")).andReturn();
        assertThat(saved.getResponse().getHeader("Content-Disposition")).startsWith("attachment;");
    }

    private JsonNode createFolder(String name, String parentId, int status) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("name", name);
        body.put("parentId", parentId);
        return call(withJson(post(BASE + "/folders").header("Authorization", token()), body), status);
    }

    private static JsonNode folder(JsonNode tree, String id) {
        for (JsonNode f : tree.path("folders")) {
            if (f.path("id").asText().equals(id)) {
                return f;
            }
        }
        return com.fasterxml.jackson.databind.node.MissingNode.getInstance();
    }

    @Test
    void permissions() throws Exception {
        String viewer = TestJwt.user().perms("design.media.view").bearer();
        call(get(BASE).header("Authorization", viewer), 200);
        var request = multipart(BASE).file(file("a.png", image("png", 20, 20)));
        call(request.header("Authorization", viewer), 403);
        call(get(BASE), 401);
        call(get(BASE + "/deleted").header("Authorization", viewer), 403);
        call(get(BASE + "/folders").header("Authorization", viewer), 200);
        call(withJson(post(BASE + "/folders").header("Authorization", viewer), Map.of("name", "X")), 403);
        call(
                withJson(
                        post(BASE + "/move").header("Authorization", viewer),
                        Map.of("ids", java.util.List.of(UUID.randomUUID()))),
                403);
        call(
                withJson(
                        post(BASE + "/delete").header("Authorization", viewer),
                        Map.of("ids", java.util.List.of(UUID.randomUUID()))),
                403);
        call(delete(BASE + "/folders/" + UUID.randomUUID()).header("Authorization", viewer), 403);
        // pinning needs only view: an unknown image is simply not pinned
        call(
                withJson(
                        post(BASE + "/pin").header("Authorization", viewer),
                        Map.of("ids", java.util.List.of(UUID.randomUUID()), "pinned", true)),
                200);
        call(get(BASE + "/folders"), 401);
    }

    private MockHttpServletRequestBuilder withJson(MockHttpServletRequestBuilder request, Object body)
            throws Exception {
        return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private static String code(JsonNode error) {
        return error.path("error").path("code").asText();
    }

    @Test
    void ownScopedPeopleSeeAndChangeOnlyTheirOwnImages() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        String[] perms = {"design.media.view", "design.media.create", "design.media.update", "design.media.delete"};
        String[] own = java.util.Arrays.stream(perms).map(p -> p + "@OWN").toArray(String[]::new);
        String ann = TestJwt.user().name("Ann Own").perms(perms).scopes(own).bearer();
        String bob = TestJwt.user().name("Bob Own").perms(perms).scopes(own).bearer();

        String annImage = upload(ann, file("ann-" + run + ".png", image("png", 300, 200)))
                .path("uploaded")
                .path(0)
                .path("id")
                .asText();
        upload(bob, file("bob-" + run + ".png", image("png", 300, 200)));

        // each lists only their own; an ALL-scoped designer sees both
        JsonNode bobList = call(get(BASE + "?q=" + run).header("Authorization", bob), 200);
        assertThat(bobList.path("data").size()).isEqualTo(1);
        assertThat(bobList.path("data").path(0).path("name").asText()).startsWith("bob-");
        assertThat(call(get(BASE + "?q=" + run).header("Authorization", token()), 200)
                        .path("data")
                        .size())
                .isEqualTo(2);

        // someone else's image is "not found", for reading and for changing
        call(get(BASE + "/" + annImage).header("Authorization", bob), 404);
        call(delete(BASE + "/" + annImage).header("Authorization", bob), 404);
        call(get(BASE + "/" + annImage).header("Authorization", ann), 200);

        // folder names are each person's own: both may have "Brand"
        String folders = BASE + "/folders";
        call(
                post(folders)
                        .header("Authorization", ann)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Brand " + run))),
                201);
        call(
                post(folders)
                        .header("Authorization", bob)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Brand " + run))),
                201);
        assertThat(call(get(folders).header("Authorization", bob), 200)
                        .path("data")
                        .toString())
                .contains("Brand " + run);
    }
}
