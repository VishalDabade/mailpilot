package com.mailpilot.delivery.precheck.infrastructure;

import com.mailpilot.delivery.precheck.application.LinkProber;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Locale;
import javax.net.ssl.SSLException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Opens web addresses with the JDK's HTTP client: HEAD first, GET when a site does not answer HEAD, following
 * at most {@link #MAX_REDIRECTS} redirects by hand. Every address on the way is looked up first and refused
 * when it is private, local or otherwise not on the public internet, so the check cannot be used to reach
 * MailPilot's own network. Bodies are never read.
 */
@Component
public class HttpLinkProber implements LinkProber {

    static final int MAX_REDIRECTS = 5;
    private static final String AGENT = "Mozilla/5.0 (compatible; MailPilot link check)";

    private final HttpClient client;
    private final Duration timeout;
    private final boolean allowPrivate;

    public HttpLinkProber(
            @Value("${mailpilot.delivery.pre-send.timeout:6s}") Duration timeout,
            @Value("${mailpilot.delivery.pre-send.allow-private-addresses:false}") boolean allowPrivate) {
        this.timeout = timeout;
        this.allowPrivate = allowPrivate;
        this.client = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public Probe probe(URI start, boolean image) {
        URI uri = start;
        try {
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                if (!allowed(uri.getHost())) {
                    return Probe.of(Outcome.PRIVATE);
                }
                HttpResponse<?> r = send(uri, "HEAD");
                int status = r.statusCode();
                if (status == 405 || status == 501 || status == 403 || status == 400 || status == 404) {
                    // some sites answer HEAD badly: ask as a browser does
                    r = send(uri, "GET");
                    status = r.statusCode();
                }
                if (status >= 300 && status < 400) {
                    String location = r.headers().firstValue("location").orElse(null);
                    if (location == null) {
                        return new Probe(Outcome.OK, status, null, -1);
                    }
                    URI next = uri.resolve(location.trim().replace(" ", "%20"));
                    String scheme =
                            next.getScheme() == null ? "" : next.getScheme().toLowerCase(Locale.ROOT);
                    if (!(scheme.equals("http") || scheme.equals("https")) || next.getHost() == null) {
                        return new Probe(Outcome.OK, status, null, -1);
                    }
                    uri = next;
                    continue;
                }
                String type = r.headers().firstValue("content-type").orElse(null);
                long bytes = r.headers().firstValueAsLong("content-length").orElse(-1);
                if (status >= 200 && status < 300) {
                    boolean isImage =
                            type != null && type.toLowerCase(Locale.ROOT).startsWith("image/");
                    return new Probe(image && !isImage ? Outcome.NOT_IMAGE : Outcome.OK, status, type, bytes);
                }
                Outcome o = status == 404 || status == 410
                        ? Outcome.BROKEN
                        : status >= 500 ? Outcome.ERROR : Outcome.REFUSED;
                return new Probe(o, status, type, bytes);
            }
            return Probe.of(Outcome.ERROR);
        } catch (UnknownHostException e) {
            return Probe.of(Outcome.UNKNOWN_HOST);
        } catch (SSLException e) {
            return Probe.of(Outcome.ERROR);
        } catch (HttpTimeoutException | ConnectException e) {
            return Probe.of(Outcome.NO_ANSWER);
        } catch (IOException | IllegalArgumentException e) {
            return Probe.of(e.getCause() instanceof UnknownHostException ? Outcome.UNKNOWN_HOST : Outcome.NO_ANSWER);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Probe.of(Outcome.NO_ANSWER);
        }
    }

    private HttpResponse<?> send(URI uri, String method) throws IOException, InterruptedException {
        HttpRequest.Builder b = HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .header("User-Agent", AGENT)
                .header("Accept", "*/*");
        if (method.equals("HEAD")) {
            return client.send(
                    b.method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.discarding());
        }
        HttpResponse<InputStream> r = client.send(b.GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        r.body().close(); // only the status and headers are wanted
        return r;
    }

    /** May this host be opened? Public hosts only, unless private ones are allowed (tests). */
    protected boolean allowed(String host) throws UnknownHostException {
        return allowPrivate || publicHost(host);
    }

    /** Every address the name has is on the public internet. */
    static boolean publicHost(String host) throws UnknownHostException {
        if (host == null || host.isBlank()) {
            return false;
        }
        String h = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
        if (h.equalsIgnoreCase("localhost") || h.toLowerCase(Locale.ROOT).endsWith(".localhost")) {
            return false;
        }
        for (InetAddress a : InetAddress.getAllByName(h)) {
            if (!publicAddress(a)) {
                return false;
            }
        }
        return true;
    }

    static boolean publicAddress(InetAddress a) {
        if (a.isAnyLocalAddress()
                || a.isLoopbackAddress()
                || a.isLinkLocalAddress()
                || a.isSiteLocalAddress()
                || a.isMulticastAddress()) {
            return false;
        }
        byte[] b = a.getAddress();
        if (b.length == 16) {
            boolean mapped = true;
            for (int i = 0; i < 10; i++) {
                mapped &= b[i] == 0;
            }
            if (mapped && (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff) {
                byte[] v4 = {b[12], b[13], b[14], b[15]};
                try {
                    return publicAddress(InetAddress.getByAddress(v4));
                } catch (UnknownHostException e) {
                    return false;
                }
            }
            int first = b[0] & 0xff;
            return (first & 0xfe) != 0xfc; // fc00::/7, unique local
        }
        int x = b[0] & 0xff;
        int y = b[1] & 0xff;
        return !(x == 0
                || x == 127
                || (x == 100 && y >= 64 && y <= 127) // carrier-grade NAT
                || (x == 192 && y == 0 && (b[2] & 0xff) == 0)
                || (x == 198 && (y == 18 || y == 19)) // benchmarking
                || x >= 240);
    }
}
