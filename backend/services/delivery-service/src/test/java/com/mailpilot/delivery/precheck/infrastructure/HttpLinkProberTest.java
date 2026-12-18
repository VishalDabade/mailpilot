package com.mailpilot.delivery.precheck.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.delivery.precheck.application.LinkProber.Outcome;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HttpLinkProberTest {

    private HttpServer server;
    private String base;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/ok", x -> answer(x, 200, "text/html", null));
        server.createContext("/gone", x -> answer(x, 404, "text/html", null));
        server.createContext("/moved", x -> answer(x, 301, null, "/ok"));
        server.createContext("/loop", x -> answer(x, 302, null, "/loop"));
        server.createContext("/to-private", x -> answer(x, 302, null, "http://10.0.0.1/admin"));
        server.createContext("/no-head", x -> {
            if (x.getRequestMethod().equals("HEAD")) {
                answer(x, 405, null, null);
            } else {
                answer(x, 200, "text/html", null);
            }
        });
        server.createContext("/logo.png", x -> answer(x, 200, "image/png", null));
        server.createContext("/forbidden", x -> answer(x, 403, "text/html", null));
        server.createContext("/broken-server", x -> answer(x, 503, "text/html", null));
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static void answer(HttpExchange x, int status, String type, String location) throws IOException {
        if (type != null) {
            x.getResponseHeaders().add("Content-Type", type);
        }
        if (location != null) {
            x.getResponseHeaders().add("Location", location);
        }
        x.sendResponseHeaders(status, -1);
        x.close();
    }

    private Outcome open(String path, boolean image) {
        return new HttpLinkProber(Duration.ofSeconds(3), true)
                .probe(URI.create(base + path), image)
                .outcome();
    }

    @Test
    void readsWhatTheSiteAnswers() {
        assertThat(open("/ok", false)).isEqualTo(Outcome.OK);
        assertThat(open("/gone", false)).isEqualTo(Outcome.BROKEN);
        assertThat(open("/moved", false)).isEqualTo(Outcome.OK);
        assertThat(open("/loop", false)).isEqualTo(Outcome.ERROR);
        assertThat(open("/no-head", false)).isEqualTo(Outcome.OK);
        assertThat(open("/forbidden", false)).isEqualTo(Outcome.REFUSED);
        assertThat(open("/broken-server", false)).isEqualTo(Outcome.ERROR);
    }

    @Test
    void imagesMustBeImages() {
        assertThat(open("/logo.png", true)).isEqualTo(Outcome.OK);
        assertThat(open("/ok", true)).isEqualTo(Outcome.NOT_IMAGE);
    }

    @Test
    void neverOpensPrivateAddresses() {
        HttpLinkProber guarded = new HttpLinkProber(Duration.ofSeconds(3), false);
        assertThat(guarded.probe(URI.create(base + "/ok"), false).outcome()).isEqualTo(Outcome.PRIVATE);
        assertThat(guarded.probe(URI.create("http://localhost:1/x"), false).outcome())
                .isEqualTo(Outcome.PRIVATE);
        assertThat(guarded.probe(URI.create("http://169.254.169.254/latest/meta-data"), false)
                        .outcome())
                .isEqualTo(Outcome.PRIVATE);
        assertThat(guarded.probe(URI.create("http://[::1]:1/x"), false).outcome())
                .isEqualTo(Outcome.PRIVATE);
    }

    @Test
    void aRedirectToAPrivateAddressIsStopped() {
        // only the local test server is let through: every hop after it is checked as usual
        HttpLinkProber prober = new HttpLinkProber(Duration.ofSeconds(3), false) {
            @Override
            protected boolean allowed(String host) throws java.net.UnknownHostException {
                return host.equals("127.0.0.1") || super.allowed(host);
            }
        };
        assertThat(prober.probe(URI.create(base + "/moved"), false).outcome()).isEqualTo(Outcome.OK);
        assertThat(prober.probe(URI.create(base + "/to-private"), false).outcome())
                .isEqualTo(Outcome.PRIVATE);
    }

    @Test
    void knowsWhichAddressesArePublic() throws Exception {
        for (String a : new String[] {
            "127.0.0.1",
            "10.1.2.3",
            "172.16.0.1",
            "192.168.1.1",
            "169.254.1.1",
            "100.64.0.1",
            "0.0.0.0",
            "::1",
            "fd00::1",
            "fe80::1",
            "::ffff:10.0.0.1",
            "224.0.0.1"
        }) {
            assertThat(HttpLinkProber.publicAddress(InetAddress.getByName(a)))
                    .as(a)
                    .isFalse();
        }
        for (String a : new String[] {"8.8.8.8", "1.1.1.1", "2606:4700:4700::1111"}) {
            assertThat(HttpLinkProber.publicAddress(InetAddress.getByName(a)))
                    .as(a)
                    .isTrue();
        }
    }

    @Test
    void anUnknownSiteIsReported() {
        assertThat(new HttpLinkProber(Duration.ofSeconds(3), false)
                        .probe(URI.create("https://no-such-site.invalid/x"), false)
                        .outcome())
                .isIn(Outcome.UNKNOWN_HOST, Outcome.PRIVATE);
    }
}
