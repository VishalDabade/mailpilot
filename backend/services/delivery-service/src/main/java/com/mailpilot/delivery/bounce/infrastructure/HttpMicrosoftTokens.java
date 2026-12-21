package com.mailpilot.delivery.bounce.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.delivery.bounce.application.MailboxReader.MailboxFailure;
import com.mailpilot.delivery.bounce.application.MicrosoftTokens;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Asks Microsoft Entra for app-only tokens (client credentials) at {@code <login-url>/<tenant>/oauth2/v2.0/token}.
 * Tokens are kept in memory, by resource, tenant, app and a hash of the secret, until a minute before they expire.
 * The secret is sent only to Microsoft and never logged.
 */
@Component
public class HttpMicrosoftTokens implements MicrosoftTokens {

    private static final Duration EARLY = Duration.ofMinutes(1);

    private record Cached(String token, Instant until) {}

    private final Map<String, Cached> cache = new ConcurrentHashMap<>();
    private final HttpClient http;
    private final ObjectMapper json;
    private final Clock clock;
    private final String loginUrl;
    private final Duration timeout;

    public HttpMicrosoftTokens(
            ObjectMapper json,
            Clock clock,
            @Value("${mailpilot.delivery.microsoft.login-url:https://login.microsoftonline.com}") String loginUrl,
            @Value("${mailpilot.delivery.bounces.timeout:20s}") Duration timeout) {
        this.json = json;
        this.clock = clock;
        this.loginUrl = loginUrl.replaceAll("/+$", "");
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public String token(String tenant, String clientId, String secret, Resource resource) throws MailboxFailure {
        String key = key(tenant, clientId, secret, resource);
        Cached c = cache.get(key);
        Instant now = Instant.now(clock);
        if (c != null && now.isBefore(c.until())) {
            return c.token();
        }
        String form = Map.of(
                        "client_id",
                        clientId,
                        "client_secret",
                        secret,
                        "scope",
                        resource.scope(),
                        "grant_type",
                        "client_credentials")
                .entrySet()
                .stream()
                .map(e -> enc(e.getKey()) + "=" + enc(e.getValue()))
                .collect(Collectors.joining("&"));
        HttpRequest request = HttpRequest.newBuilder(URI.create(loginUrl + "/" + enc(tenant) + "/oauth2/v2.0/token"))
                .timeout(timeout)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new MailboxFailure("Microsoft's sign-in service could not be reached: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MailboxFailure("Signing in with Microsoft was interrupted", e);
        }
        JsonNode body;
        try {
            body = json.readTree(response.body() == null ? "{}" : response.body());
        } catch (IOException e) {
            throw new MailboxFailure("Microsoft's sign-in service gave an answer MailPilot could not read", e);
        }
        String token = body.path("access_token").asText("");
        if (response.statusCode() != 200 || token.isEmpty()) {
            throw new MailboxFailure(refusal(body, resource), null);
        }
        long seconds = body.path("expires_in").asLong(3600);
        cache.put(key, new Cached(token, now.plusSeconds(seconds).minus(EARLY)));
        return token;
    }

    @Override
    public void forget(String tenant, String clientId, String secret, Resource resource) {
        cache.remove(key(tenant, clientId, secret, resource));
    }

    private static String key(String tenant, String clientId, String secret, Resource resource) {
        return resource + "|" + tenant + "|" + clientId + "|" + sha256(secret);
    }

    /** Microsoft's refusal in words for people, with what to do (AADSTS codes). */
    static String refusal(JsonNode body, Resource resource) {
        String description = body.path("error_description").asText("");
        String first = description.lines().findFirst().orElse("").trim();
        if (description.contains("AADSTS7000215") || description.contains("AADSTS7000222")) {
            return "Microsoft refused the client secret: it is wrong or has expired. Copy the secret's Value (not its"
                    + " ID) from the app's Certificates & secrets, or make a new one.";
        }
        if (description.contains("AADSTS700016")) {
            return "Microsoft has no app with this Application (client) ID in this tenant. Check both ids on the"
                    + " app's Overview page.";
        }
        if (description.contains("AADSTS90002") || description.contains("AADSTS900023")) {
            return "Microsoft does not know this tenant. Enter the Directory (tenant) ID from the app's Overview page.";
        }
        if (description.contains("AADSTS1002012") || description.contains("AADSTS70011")) {
            return "Microsoft refused the request's scope. MailPilot asks for " + resource.scope()
                    + "; check the app's API" + " permissions.";
        }
        String error = body.path("error").asText("");
        if (first.isEmpty() && error.isEmpty()) {
            return "Microsoft refused to give MailPilot a token";
        }
        String said = first.isEmpty() ? error : first;
        return "Microsoft refused to give MailPilot a token: " + (said.length() > 300 ? said.substring(0, 300) : said);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
