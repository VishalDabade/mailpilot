package com.mailpilot.delivery.bounce.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.delivery.bounce.application.GraphMailbox;
import com.mailpilot.delivery.bounce.application.MailboxReader.Fetched;
import com.mailpilot.delivery.bounce.application.MailboxReader.MailboxFailure;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Microsoft Graph over HTTPS, only with GET. New emails come from the folder's delta query (emails created in
 * the folder since the last link), each email's bytes from {@code /messages/{id}/$value}. Emails over
 * {@link ImapMailboxReader#MAX_BYTES} are kept without their attachments, as over IMAP.
 */
@Component
public class HttpGraphMailbox implements GraphMailbox {

    /** Emails larger than this are not downloaded whole: only their headers are kept. */
    static final int MAX_DOWNLOAD = 30_000_000;

    private static final int MAX_JSON = 5_000_000;
    /** One request, from connecting to the last byte. */
    private static final Duration WHOLE_REQUEST = Duration.ofMinutes(2);

    private record Answer(int status, byte[] body) {}

    private final HttpClient http;
    private final ObjectMapper json;
    private final Clock clock;
    private final String base;
    private final Duration timeout;

    public HttpGraphMailbox(
            ObjectMapper json,
            Clock clock,
            @Value("${mailpilot.delivery.microsoft.graph-url:https://graph.microsoft.com/v1.0}") String graphUrl,
            @Value("${mailpilot.delivery.bounces.timeout:20s}") Duration timeout) {
        this.json = json;
        this.clock = clock;
        this.base = graphUrl.replaceAll("/+$", "");
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public void check(Box box) throws MailboxFailure {
        ok(get(box, folderUrl(box, folderId(box)) + "/messages?$top=1&$select=id", MAX_JSON, 0), box);
    }

    @Override
    public Page read(Box box, String cursor, int max, int firstDays) throws MailboxFailure {
        Answer a = null;
        if (cursor != null && cursor.startsWith(base + "/")) { // the token goes nowhere but Graph
            a = get(box, cursor, MAX_JSON, max);
            if (a.status() == 410 || (a.status() == 400 && syncStateLost(a))) {
                a = null; // Microsoft no longer knows where reading got to
            }
        }
        if (a == null) {
            Instant since = Instant.now(clock).minus(Duration.ofDays(firstDays)).truncatedTo(ChronoUnit.SECONDS);
            a = get(
                    box,
                    folderUrl(box, folderId(box)) + "/messages/delta?changeType=created&$select=id,receivedDateTime"
                            + "&$filter=" + enc("receivedDateTime ge " + since),
                    MAX_JSON,
                    max);
        }
        JsonNode page = ok(a, box);
        List<Fetched> emails = new ArrayList<>();
        for (JsonNode m : page.path("value")) {
            String id = m.path("id").asText("");
            if (id.isEmpty() || m.has("@removed")) {
                continue;
            }
            Fetched f = fetch(box, id, instant(m.path("receivedDateTime").asText("")));
            if (f != null) {
                emails.add(f);
            }
        }
        String next = page.path("@odata.nextLink").asText("");
        String link = next.isEmpty() ? page.path("@odata.deltaLink").asText("") : next;
        if (link.isEmpty()) {
            throw new MailboxFailure("Microsoft gave an answer MailPilot could not read", null);
        }
        return new Page(link, emails, !next.isEmpty());
    }

    /** Null when the email is gone by now. */
    private Fetched fetch(Box box, String id, Instant receivedAt) throws MailboxFailure {
        Answer a = get(box, userUrl(box) + "/messages/" + enc(id) + "/$value", MAX_DOWNLOAD, 0);
        if (a.status() == 404) {
            return null;
        }
        if (a.status() != 200) {
            throw refused(a, box);
        }
        byte[] raw = a.body();
        boolean large = raw.length > ImapMailboxReader.MAX_BYTES;
        if (large) {
            raw = raw.length > MAX_DOWNLOAD ? headers(raw) : slim(raw);
        }
        return new Fetched(number(id), raw, receivedAt, large);
    }

    private static byte[] slim(byte[] raw) {
        try {
            byte[] slim = ImapMailboxReader.slim(new MimeMessage((Session) null, new ByteArrayInputStream(raw)));
            return slim == null ? headers(raw) : slim;
        } catch (MessagingException e) {
            return headers(raw);
        }
    }

    /** Everything up to the first empty line. */
    private static byte[] headers(byte[] raw) {
        for (int i = 0; i + 3 < raw.length; i++) {
            if (raw[i] == '\r' && raw[i + 1] == '\n' && raw[i + 2] == '\r' && raw[i + 3] == '\n') {
                return Arrays.copyOf(raw, i + 4);
            }
        }
        return Arrays.copyOf(raw, Math.min(raw.length, ImapMailboxReader.MAX_BYTES));
    }

    // ---- folders

    private String userUrl(Box box) {
        return base + "/users/" + enc(box.address());
    }

    private String folderUrl(Box box, String id) {
        return userUrl(box) + "/mailFolders/" + enc(id);
    }

    /** INBOX is known to Graph by that name in every language; other folders are found by their name. */
    private String folderId(Box box) throws MailboxFailure {
        String id = null;
        for (String part : box.folder().split("/")) {
            String name = part.trim();
            if (name.isEmpty()) {
                continue;
            }
            if (id == null && name.equalsIgnoreCase("INBOX")) {
                id = "inbox";
                continue;
            }
            String list = id == null ? userUrl(box) + "/mailFolders" : folderUrl(box, id) + "/childFolders";
            String filter = "displayName eq '" + name.replace("'", "''") + "'";
            JsonNode found = ok(get(box, list + "?$select=id&$filter=" + enc(filter), MAX_JSON, 0), box);
            id = found.path("value").path(0).path("id").asText("");
            if (id.isEmpty()) {
                throw new MailboxFailure("There is no folder named " + box.folder() + " in this mailbox", null);
            }
        }
        return id == null ? "inbox" : id;
    }

    // ---- requests

    /**
     * @param limit at most this many bytes are read, and one more when there are more
     * @param pageSize the most entries per page, 0 for Graph's own
     */
    private Answer get(Box box, String url, int limit, int pageSize) throws MailboxFailure {
        String prefer = "IdType=\"ImmutableId\"" + (pageSize > 0 ? ", odata.maxpagesize=" + pageSize : "");
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(timeout)
                    .header("Authorization", "Bearer " + box.token())
                    .header("Prefer", prefer)
                    .GET()
                    .build();
        } catch (IllegalArgumentException e) {
            throw new MailboxFailure("Microsoft gave a link MailPilot could not follow", e);
        }
        // the request's own timeout ends with the headers; this one covers the body too
        FutureTask<Answer> task = new FutureTask<>(() -> {
            HttpResponse<InputStream> r = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = r.body()) {
                return new Answer(r.statusCode(), in.readNBytes(limit + 1));
            }
        });
        Thread.ofVirtual().name("graph-mailbox").start(task);
        try {
            return task.get(WHOLE_REQUEST.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            throw new MailboxFailure("Reading the mailbox was interrupted", e);
        } catch (TimeoutException e) {
            task.cancel(true);
            throw new MailboxFailure("Microsoft Graph took too long to answer; MailPilot tries again", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            String why = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
            throw new MailboxFailure("Microsoft Graph could not be reached: " + why, cause);
        }
    }

    private JsonNode ok(Answer a, Box box) throws MailboxFailure {
        if (a.status() != 200) {
            throw refused(a, box);
        }
        try {
            return json.readTree(a.body());
        } catch (IOException e) {
            throw new MailboxFailure("Microsoft gave an answer MailPilot could not read", e);
        }
    }

    private boolean syncStateLost(Answer a) {
        String code = error(a).path("code").asText("").toLowerCase(Locale.ROOT);
        return code.contains("syncstate") || code.contains("resync");
    }

    private JsonNode error(Answer a) {
        try {
            return json.readTree(a.body()).path("error");
        } catch (IOException e) {
            return json.createObjectNode();
        }
    }

    /** Microsoft's refusal in words for people, with what to do. */
    private MailboxFailure refused(Answer a, Box box) {
        JsonNode error = error(a);
        String code = error.path("code").asText("");
        if (a.status() == 401 || a.status() == 403) {
            return new MailboxFailure(
                    "Microsoft gave MailPilot a token, but the app may not read this mailbox. In the app's API"
                            + " permissions add Microsoft Graph, Application permissions, Mail.Read (not Delegated)"
                            + " and choose Grant admin consent. If the app is limited to some mailboxes, include this"
                            + " one. A change can take some minutes to work.",
                    null);
        }
        if (a.status() == 404 && !code.equalsIgnoreCase("ErrorItemNotFound")) {
            return new MailboxFailure(
                    "Microsoft 365 has no mailbox " + box.address() + " in this tenant. Check the address and the"
                            + " Directory (tenant) ID.",
                    null);
        }
        if (a.status() == 429 || a.status() >= 500) {
            return new MailboxFailure("Microsoft Graph is busy for now; MailPilot tries again", null);
        }
        String said = error.path("message").asText("");
        if (said.isEmpty()) {
            said = code.isEmpty() ? "status " + a.status() : code;
        }
        return new MailboxFailure(
                "The mailbox could not be read: " + (said.length() > 300 ? said.substring(0, 300) : said), null);
    }

    // ---- small things

    private static Instant instant(String s) {
        try {
            return s.isEmpty() ? null : Instant.parse(s);
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** Graph's ids are text; the same email always gives the same number. */
    static long number(String id) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(id.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.wrap(hash).getLong() & Long.MAX_VALUE;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
