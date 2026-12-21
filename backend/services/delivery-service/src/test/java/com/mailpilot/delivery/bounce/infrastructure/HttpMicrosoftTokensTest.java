package com.mailpilot.delivery.bounce.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.delivery.bounce.application.MailboxReader.MailboxFailure;
import com.mailpilot.delivery.bounce.application.MicrosoftTokens.Resource;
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
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Tokens from a fake Microsoft Entra: the request sent, reuse until expiry, and refusals in words. */
class HttpMicrosoftTokensTest {

    private HttpServer server;
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<String> forms = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile String answer = "{\"access_token\":\"tok-1\",\"expires_in\":3600,\"token_type\":\"Bearer\"}";
    private Instant now = Instant.parse("2026-12-19T10:00:00Z");

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            forms.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private HttpMicrosoftTokens tokens() {
        Clock clock = new Clock() {
            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now;
            }
        };
        return new HttpMicrosoftTokens(
                new ObjectMapper(),
                clock,
                "http://127.0.0.1:" + server.getAddress().getPort() + "/",
                Duration.ofSeconds(5));
    }

    @Test
    void asksForAnAppOnlyTokenAndReusesItUntilShortlyBeforeItExpires() throws Exception {
        HttpMicrosoftTokens t = tokens();
        assertThat(t.token("contoso.onmicrosoft.com", "app-1", "s3cret&=", Resource.IMAP))
                .isEqualTo("tok-1");
        assertThat(paths).containsExactly("/contoso.onmicrosoft.com/oauth2/v2.0/token");
        String form = URLDecoder.decode(forms.get(0), StandardCharsets.UTF_8);
        assertThat(form)
                .contains("grant_type=client_credentials")
                .contains("client_id=app-1")
                .contains("scope=https://outlook.office365.com/.default");
        assertThat(forms.get(0)).contains("client_secret=s3cret%26%3D");

        // reused while valid; a new secret asks again
        assertThat(t.token("contoso.onmicrosoft.com", "app-1", "s3cret&=", Resource.IMAP))
                .isEqualTo("tok-1");
        assertThat(paths).hasSize(1);
        t.token("contoso.onmicrosoft.com", "app-1", "other", Resource.IMAP);
        assertThat(paths).hasSize(2);

        // a minute before it expires, a new one
        now = now.plusSeconds(3600 - 59);
        answer = "{\"access_token\":\"tok-2\",\"expires_in\":3600}";
        assertThat(t.token("contoso.onmicrosoft.com", "app-1", "s3cret&=", Resource.IMAP))
                .isEqualTo("tok-2");
    }

    @Test
    void graphHasItsOwnTokenAndAForgottenOneIsAskedAgain() throws Exception {
        HttpMicrosoftTokens t = tokens();
        t.token("contoso", "app-1", "s", Resource.IMAP);
        t.token("contoso", "app-1", "s", Resource.GRAPH);
        t.token("contoso", "app-1", "s", Resource.GRAPH);
        assertThat(forms).hasSize(2);
        assertThat(URLDecoder.decode(forms.get(1), StandardCharsets.UTF_8))
                .contains("scope=https://graph.microsoft.com/.default");

        t.forget("contoso", "app-1", "s", Resource.GRAPH);
        t.token("contoso", "app-1", "s", Resource.IMAP);
        assertThat(forms).hasSize(2);
        t.token("contoso", "app-1", "s", Resource.GRAPH);
        assertThat(forms).hasSize(3);
    }

    @Test
    void refusalsSayWhatToFix() {
        status = 401;
        answer = "{\"error\":\"invalid_client\",\"error_description\":\"AADSTS7000215: Invalid client secret provided."
                + "\\r\\nTrace ID: x\"}";
        assertThatThrownBy(() -> tokens().token("t", "app", "bad", Resource.IMAP))
                .isInstanceOf(MailboxFailure.class)
                .hasMessageContaining("client secret")
                .hasMessageContaining("Value");

        status = 400;
        answer = "{\"error\":\"unauthorized_client\",\"error_description\":\"AADSTS700016: Application with identifier"
                + " 'x' was not found in the directory.\"}";
        assertThatThrownBy(() -> tokens().token("t", "app", "s", Resource.IMAP))
                .hasMessageContaining("Application (client) ID");

        answer = "{\"error\":\"invalid_request\",\"error_description\":\"AADSTS90002: Tenant 'x' not found.\"}";
        assertThatThrownBy(() -> tokens().token("t", "app", "s", Resource.IMAP))
                .hasMessageContaining("Directory (tenant) ID");

        answer = "{\"error\":\"server_error\",\"error_description\":\"AADSTS50000: Something else.\\r\\nTrace\"}";
        assertThatThrownBy(() -> tokens().token("t", "app", "s", Resource.IMAP))
                .hasMessage("Microsoft refused to give MailPilot a token: AADSTS50000: Something else.");
    }

    @Test
    void anUnreachableServiceIsSaidSo() {
        HttpMicrosoftTokens t = tokens();
        server.stop(0);
        assertThatThrownBy(() -> t.token("t", "app", "s", Resource.IMAP))
                .isInstanceOf(MailboxFailure.class)
                .hasMessageContaining("could not be reached");
    }
}
