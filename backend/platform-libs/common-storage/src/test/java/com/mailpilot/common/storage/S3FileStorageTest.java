package com.mailpilot.common.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class S3FileStorageTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T10:00:00Z"), ZoneOffset.UTC);

    /** A tiny S3: buckets and objects in memory, every request must carry a SigV4 header. */
    private HttpServer server;

    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    private final Map<String, String> types = new ConcurrentHashMap<>();
    private final List<String> buckets = new CopyOnWriteArrayList<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();

    private S3FileStorage storage;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
        storage = storage(1024);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private S3FileStorage storage(long max) {
        return new S3FileStorage(
                "http://127.0.0.1:" + server.getAddress().getPort(),
                null,
                "mailpilot",
                "minio",
                "secret-key",
                "content",
                max,
                CLOCK);
    }

    private void handle(HttpExchange ex) throws IOException {
        String method = ex.getRequestMethod();
        String path = ex.getRequestURI().getPath();
        requests.add(method + " " + path);
        String auth = ex.getRequestHeaders().getFirst("Authorization");
        if (auth == null
                || !auth.startsWith("AWS4-HMAC-SHA256 Credential=minio/20261220/us-east-1/s3/aws4_request")
                || !auth.contains("SignedHeaders=host;x-amz-content-sha256;x-amz-date")) {
            reply(ex, 403, null);
            return;
        }
        byte[] body = ex.getRequestBody().readAllBytes();
        boolean isBucket = path.indexOf('/', 1) < 0;
        switch (method) {
            case "HEAD" -> reply(ex, (isBucket ? buckets.contains(path) : objects.containsKey(path)) ? 200 : 404, null);
            case "PUT" -> {
                if (isBucket) {
                    buckets.add(path);
                } else {
                    String declared = ex.getRequestHeaders().getFirst("x-amz-content-sha256");
                    if (!sha256(body).equals(declared)) {
                        reply(ex, 400, "<Error><Code>XAmzContentSHA256Mismatch</Code></Error>".getBytes());
                        return;
                    }
                    objects.put(path, body);
                    types.put(path, String.valueOf(ex.getRequestHeaders().getFirst("Content-Type")));
                }
                reply(ex, 200, null);
            }
            case "GET" -> {
                byte[] data = objects.get(path);
                reply(ex, data == null ? 404 : 200, data);
            }
            case "DELETE" -> {
                objects.remove(path);
                reply(ex, 204, null);
            }
            default -> reply(ex, 405, null);
        }
    }

    private static void reply(HttpExchange ex, int status, byte[] body) throws IOException {
        if (body == null || "HEAD".equals(ex.getRequestMethod())) {
            ex.sendResponseHeaders(status, -1);
        } else {
            ex.sendResponseHeaders(status, body.length);
            ex.getResponseBody().write(body);
        }
        ex.close();
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void storesReadsAndDeletesUnderTheServicePrefix() throws IOException {
        byte[] png = "fake png".getBytes(StandardCharsets.UTF_8);

        StoredFile stored = storage.store("media", "Logo.PNG", new ByteArrayInputStream(png));

        assertThat(stored.key()).matches("media/2026/12/[0-9a-f-]{36}\\.png");
        assertThat(stored.sizeBytes()).isEqualTo(png.length);
        assertThat(stored.sha256()).isEqualTo(sha256(png));
        String object = "/mailpilot/content/" + stored.key();
        assertThat(buckets).containsExactly("/mailpilot");
        assertThat(objects).containsKey(object);
        assertThat(types.get(object)).isEqualTo("image/png");

        assertThat(storage.exists(stored.key())).isTrue();
        try (InputStream in = storage.open(stored.key()).orElseThrow()) {
            assertThat(in.readAllBytes()).isEqualTo(png);
        }

        assertThat(storage.delete(stored.key())).isTrue();
        assertThat(storage.exists(stored.key())).isFalse();
        assertThat(storage.open(stored.key())).isEmpty();
        assertThat(storage.delete(stored.key())).isFalse();
    }

    @Test
    void createsTheBucketOnlyOnce() {
        storage.store("media", "a.png", new ByteArrayInputStream(new byte[] {1}));
        storage.store("media", "b.png", new ByteArrayInputStream(new byte[] {2}));

        assertThat(requests.stream().filter(r -> r.equals("PUT /mailpilot"))).hasSize(1);
    }

    @Test
    void refusesTooLargeFilesWithoutUploading() {
        S3FileStorage small = storage(4);

        assertThatThrownBy(() -> small.store("media", "a.png", new ByteArrayInputStream(new byte[5])))
                .isInstanceOf(StorageException.TooLarge.class);
        assertThat(objects).isEmpty();
    }

    @Test
    void acceptsOnlyItsOwnKeys() {
        assertThatThrownBy(() -> storage.open("../identity/secret")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.exists("media/2026/12/x.png")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.store("Bad Area", "a.png", new ByteArrayInputStream(new byte[1])))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void wrongCredentialsGiveAClearError() {
        S3FileStorage wrong = new S3FileStorage(
                "http://127.0.0.1:" + server.getAddress().getPort(),
                null,
                "mailpilot",
                "someone-else",
                "x",
                "content",
                1024,
                CLOCK);

        assertThatThrownBy(() -> wrong.exists("media/2026/12/3eb7ea7c-abbd-471a-914a-25e0df0f2cf8.jpg"))
                .isInstanceOf(StorageException.class)
                .hasMessageContaining("access key");
    }

    @Test
    void anUnreachableStoreGivesAClearError() {
        S3FileStorage away = new S3FileStorage("http://127.0.0.1:1", null, "mailpilot", "a", "b", "", 1024, CLOCK);

        assertThatThrownBy(() -> away.exists("media/2026/12/3eb7ea7c-abbd-471a-914a-25e0df0f2cf8.jpg"))
                .isInstanceOf(StorageException.class)
                .hasMessageContaining("Cannot reach");
    }

    @Test
    void refusesIncompleteSettings() {
        assertThatThrownBy(() -> new S3FileStorage("", null, "mailpilot", "a", "b", "", 1, CLOCK))
                .hasMessageContaining("endpoint");
        assertThatThrownBy(() -> new S3FileStorage("http://x:9000", null, "mailpilot", "", "b", "", 1, CLOCK))
                .hasMessageContaining("access-key");
        assertThatThrownBy(() -> new S3FileStorage("http://x:9000", null, "Bad_Bucket", "a", "b", "", 1, CLOCK))
                .hasMessageContaining("bucket");
    }
}
