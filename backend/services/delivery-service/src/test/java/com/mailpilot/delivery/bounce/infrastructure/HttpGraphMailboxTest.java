package com.mailpilot.delivery.bounce.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.delivery.bounce.application.GraphMailbox.Box;
import com.mailpilot.delivery.bounce.application.GraphMailbox.Page;
import com.mailpilot.delivery.bounce.application.MailboxReader.MailboxFailure;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A fake Microsoft Graph: what is asked, where reading goes on, large emails, and refusals in words. */
class HttpGraphMailboxTest {

    private record Reply(int status, byte[] body) {}

    private static final Box BOX = new Box("tok", "news@shop.example", "INBOX");
    private static final String INBOX = "/v1.0/users/news@shop.example/mailFolders/inbox/messages";
    private static final String MAIL = "Subject: Hello\r\nMessage-ID: <a@x>\r\n\r\nHi";

    private HttpServer server;
    private String base;
    private final Map<String, Reply> answers = new ConcurrentHashMap<>();
    private final List<String> asked = new CopyOnWriteArrayList<>();
    private final List<String> methods = new CopyOnWriteArrayList<>();
    private final List<String> tokens = new CopyOnWriteArrayList<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String url = URLDecoder.decode(exchange.getRequestURI().toString(), StandardCharsets.UTF_8);
            asked.add(url);
            methods.add(exchange.getRequestMethod());
            tokens.add(exchange.getRequestHeaders().getFirst("Authorization"));
            Reply r = answers.entrySet().stream()
                    .filter(e -> url.startsWith(e.getKey()))
                    .max(Map.Entry.comparingByKey(java.util.Comparator.comparingInt(String::length)))
                    .map(Map.Entry::getValue)
                    .orElse(new Reply(404, error("ErrorItemNotFound", "gone")));
            exchange.sendResponseHeaders(r.status(), r.body().length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(r.body());
            }
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1.0";
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private HttpGraphMailbox graph() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-21T10:00:00.123Z"), ZoneOffset.UTC);
        return new HttpGraphMailbox(new ObjectMapper(), clock, base + "/", Duration.ofSeconds(5));
    }

    private void answer(String url, int status, String body) {
        answers.put(url, new Reply(status, body.getBytes(StandardCharsets.UTF_8)));
    }

    private static byte[] error(String code, String message) {
        return ("{\"error\":{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}}")
                .getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void aFirstReadTakesTheLastDaysAndTheNextGoesOnFromTheLink() throws Exception {
        answer(
                INBOX + "/delta?changeType=created",
                200,
                "{\"value\":[{\"id\":\"m1=\",\"receivedDateTime\":\"2026-12-20T09:00:00Z\"},"
                        + "{\"id\":\"gone\",\"receivedDateTime\":\"2026-12-20T09:01:00Z\"},"
                        + "{\"id\":\"m0\",\"@removed\":{\"reason\":\"deleted\"}}],"
                        + "\"@odata.nextLink\":\"" + base + "/next?$skiptoken=1\"}");
        answer("/v1.0/users/news@shop.example/messages/m1=/$value", 200, MAIL);
        answer("/v1.0/next?$skiptoken=1", 200, "{\"value\":[],\"@odata.deltaLink\":\"" + base + "/d?$deltatoken=2\"}");

        Page first = graph().read(BOX, null, 50, 7);
        assertThat(asked.get(0)).contains("$filter=receivedDateTime ge 2026-12-14T10:00:00Z");
        assertThat(first.more()).isTrue();
        assertThat(first.emails()).hasSize(1); // one was deleted meanwhile, one is a removal
        assertThat(new String(first.emails().get(0).raw(), StandardCharsets.UTF_8))
                .isEqualTo(MAIL);
        assertThat(first.emails().get(0).receivedAt()).isEqualTo("2026-12-20T09:00:00Z");
        assertThat(first.emails().get(0).headersOnly()).isFalse();
        assertThat(first.emails().get(0).uid()).isPositive().isEqualTo(HttpGraphMailbox.number("m1="));

        Page second = graph().read(BOX, first.cursor(), 50, 7);
        assertThat(second.more()).isFalse();
        assertThat(second.emails()).isEmpty();
        assertThat(second.cursor()).isEqualTo(base + "/d?$deltatoken=2");
        assertThat(methods).containsOnly("GET");
        assertThat(tokens).containsOnly("Bearer tok");
    }

    @Test
    void anExpiredOrForeignLinkStartsAgain() throws Exception {
        answer("/v1.0/old", 410, "{\"error\":{\"code\":\"SyncStateNotFound\"}}");
        answer(INBOX + "/delta", 200, "{\"value\":[],\"@odata.deltaLink\":\"" + base + "/d2\"}");
        assertThat(graph().read(BOX, base + "/old", 50, 7).cursor()).isEqualTo(base + "/d2");

        // the token is never sent anywhere but Graph
        asked.clear();
        graph().read(BOX, "http://127.0.0.1:1/steal", 50, 7);
        assertThat(asked).hasSize(1).first().asString().startsWith(INBOX + "/delta");
    }

    @Test
    void aLargeEmailIsKeptWithoutItsAttachments() throws Exception {
        String big = "Subject: Big\r\nMessage-ID: <big@x>\r\nMIME-Version: 1.0\r\n"
                + "Content-Type: multipart/mixed; boundary=b\r\n\r\n"
                + "--b\r\nContent-Type: text/plain\r\n\r\nThe answer is yes\r\n"
                + "--b\r\nContent-Type: application/pdf\r\nContent-Disposition: attachment; filename=plan.pdf\r\n\r\n"
                + "x".repeat(ImapMailboxReader.MAX_BYTES) + "\r\n--b--\r\n";
        answer(
                INBOX + "/delta",
                200,
                "{\"value\":[{\"id\":\"big\",\"receivedDateTime\":\"2026-12-20T09:00:00Z\"}],\"@odata.deltaLink\":\""
                        + base + "/d\"}");
        answer("/v1.0/users/news@shop.example/messages/big/$value", 200, big);
        var email = graph().read(BOX, null, 50, 7).emails().get(0);
        assertThat(email.headersOnly()).isTrue();
        assertThat(email.raw()).hasSizeLessThan(5_000);
        assertThat(new String(email.raw(), StandardCharsets.UTF_8))
                .contains("The answer is yes")
                .contains("plan.pdf")
                .contains("<big@x>");
    }

    @Test
    void otherFoldersAreFoundByName() throws Exception {
        String users = "/v1.0/users/news@shop.example/mailFolders";
        answer(users + "?", 200, "{\"value\":[{\"id\":\"F1\"}]}");
        answer(users + "/F1/childFolders", 200, "{\"value\":[{\"id\":\"F2\"}]}");
        answer(users + "/F2/messages", 200, "{\"value\":[]}");
        graph().check(new Box("tok", "news@shop.example", "Shop's/Replies"));
        assertThat(asked.get(0)).contains("displayName eq 'Shop''s'");
        assertThat(asked.get(1)).contains("displayName eq 'Replies'");
        assertThat(asked.get(2)).startsWith(users + "/F2/messages");

        answer(users + "?", 200, "{\"value\":[]}");
        assertThatThrownBy(() -> graph().check(new Box("tok", "news@shop.example", "Nowhere")))
                .isInstanceOf(MailboxFailure.class)
                .hasMessageContaining("no folder named Nowhere");
    }

    @Test
    void refusalsSayWhatToFix() {
        answers.put(INBOX, new Reply(403, error("ErrorAccessDenied", "Access is denied.")));
        assertThatThrownBy(() -> graph().check(BOX))
                .hasMessageContaining("Mail.Read")
                .hasMessageContaining("Grant admin consent");
        answers.put(INBOX, new Reply(404, error("ErrorInvalidUser", "The requested user is invalid.")));
        assertThatThrownBy(() -> graph().check(BOX)).hasMessageContaining("no mailbox news@shop.example");
        answers.put(INBOX, new Reply(429, error("TooManyRequests", "Slow down")));
        assertThatThrownBy(() -> graph().check(BOX)).hasMessageContaining("busy");
        answers.put(INBOX, new Reply(400, error("BadRequest", "Something odd")));
        assertThatThrownBy(() -> graph().check(BOX)).hasMessage("The mailbox could not be read: Something odd");
        server.stop(0);
        assertThatThrownBy(() -> graph().check(BOX)).hasMessageContaining("could not be reached");
    }
}
