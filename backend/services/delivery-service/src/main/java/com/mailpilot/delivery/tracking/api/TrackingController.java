package com.mailpilot.delivery.tracking.api;

import com.mailpilot.delivery.tracking.application.TrackingService;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * The open image and click links of campaign emails (T-02), without signing in; the gateway passes
 * {@code /t/**} here. The image is always returned and never cached; a click goes on to the email's own
 * link at once, or shows a short page when the link is not valid. Recording never stops either.
 */
@Hidden
@RestController
public class TrackingController {

    private static final Logger LOG = LoggerFactory.getLogger(TrackingController.class);
    private static final byte[] GIF =
            Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7");
    private static final MediaType HTML = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

    private final TrackingService tracking;

    public TrackingController(TrackingService tracking) {
        this.tracking = tracking;
    }

    @GetMapping("/t/o/{token}")
    public ResponseEntity<byte[]> open(@PathVariable String token, HttpServletRequest request) {
        try {
            tracking.open(strip(token), request.getHeader(HttpHeaders.USER_AGENT), client(request));
        } catch (RuntimeException e) {
            LOG.warn("An open could not be recorded: {}", e.getMessage());
        }
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_GIF)
                .cacheControl(CacheControl.noStore().mustRevalidate().cachePrivate())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .header(HttpHeaders.EXPIRES, "0")
                .header("X-Robots-Tag", "noindex")
                .body(GIF);
    }

    @GetMapping("/t/c/{token}")
    public ResponseEntity<String> click(@PathVariable String token, HttpServletRequest request) {
        Optional<String> target;
        try {
            target = tracking.click(token, request.getHeader(HttpHeaders.USER_AGENT), client(request));
        } catch (RuntimeException e) {
            LOG.warn("A click could not be recorded: {}", e.getMessage());
            target = Optional.empty();
        }
        if (target.isPresent()) {
            try {
                return ResponseEntity.status(302)
                        .location(URI.create(target.get()))
                        .cacheControl(CacheControl.noStore())
                        .header("X-Robots-Tag", "noindex")
                        .header("Referrer-Policy", "no-referrer")
                        .build();
            } catch (IllegalArgumentException e) {
                LOG.debug("Click target is not a valid address: {}", e.getMessage());
            }
        }
        String page = "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<meta name=\"robots\" content=\"noindex\"><title>This link does not work</title>"
                + "<style>body{margin:0;font-family:Arial,Helvetica,sans-serif;background:#f4f5f7;color:#1f2937}"
                + "main{max-width:440px;margin:15vh auto;padding:32px;background:#fff;border-radius:8px;"
                + "box-shadow:0 1px 3px rgba(0,0,0,.08);text-align:center}h1{font-size:22px;margin:0 0 12px}"
                + "p{margin:0;line-height:1.5}</style></head><body><main><h1>This link does not work</h1>"
                + "<p>The link is not complete, has been changed, or its email was removed.</p></main></body></html>";
        return ResponseEntity.status(404)
                .contentType(HTML)
                .cacheControl(CacheControl.noStore())
                .header("X-Robots-Tag", "noindex")
                .body(page);
    }

    /** Some programs add an image extension. */
    private static String strip(String token) {
        int dot = token.indexOf('.');
        return dot < 0 ? token : token.substring(0, dot);
    }

    /**
     * The visitor's address: the first X-Forwarded-For entry when the request came through the gateway
     * (a local or private address), else the connection's.
     */
    static InetAddress client(HttpServletRequest request) {
        try {
            InetAddress remote = InetAddress.getByName(request.getRemoteAddr());
            String forwarded = request.getHeader("X-Forwarded-For");
            boolean viaProxy = remote.isLoopbackAddress() || remote.isSiteLocalAddress();
            if (viaProxy && forwarded != null && !forwarded.isBlank()) {
                String first = forwarded.split(",")[0].trim();
                if (first.matches("[0-9a-fA-F.:]+")) {
                    return InetAddress.getByName(first);
                }
            }
            return remote;
        } catch (UnknownHostException unreadable) {
            // the event is still counted, only without the visitor's address
            return null;
        }
    }
}
