package com.mailpilot.audience.campaign.api;

import com.mailpilot.audience.campaign.application.UnsubscribeLinks;
import com.mailpilot.audience.campaign.application.UnsubscribeLinks.Result;
import io.swagger.v3.oas.annotations.Hidden;
import java.nio.charset.StandardCharsets;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/**
 * The page behind the unsubscribe link of campaign emails (D-04), without signing in. GET shows a button;
 * POST unsubscribes (from that button, or the one-click request of mail programs). Reached through the
 * gateway at {@code /unsubscribe/<token>}.
 */
@Hidden
@RestController
public class UnsubscribeController {

    private static final MediaType HTML = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

    private final UnsubscribeLinks links;

    public UnsubscribeController(UnsubscribeLinks links) {
        this.links = links;
    }

    @GetMapping("/unsubscribe/{token}")
    public ResponseEntity<String> ask(@PathVariable String token) {
        if (!links.valid(token)) {
            return page(
                    404, "This link does not work", "The unsubscribe link is not complete or has been changed.", null);
        }
        String form = "<form method=\"post\" action=\"/unsubscribe/" + HtmlUtils.htmlEscape(token) + "\">"
                + "<button type=\"submit\">Unsubscribe</button></form>";
        return page(200, "Unsubscribe?", "You will no longer get these emails.", form);
    }

    @PostMapping("/unsubscribe/{token}")
    public ResponseEntity<String> unsubscribe(@PathVariable String token) {
        Result r = links.unsubscribe(token);
        return switch (r) {
            case INVALID ->
                page(404, "This link does not work", "The unsubscribe link is not complete or has been changed.", null);
            case ALREADY -> page(200, "You are unsubscribed", "You will not get these emails.", null);
            case UNSUBSCRIBED -> page(200, "You are unsubscribed", "You will no longer get these emails.", null);
        };
    }

    private static ResponseEntity<String> page(int status, String title, String text, String extra) {
        String html = "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<meta name=\"robots\" content=\"noindex\"><title>" + HtmlUtils.htmlEscape(title) + "</title>"
                + "<style>body{margin:0;font-family:Arial,Helvetica,sans-serif;background:#f4f5f7;color:#1f2937}"
                + "main{max-width:440px;margin:15vh auto;padding:32px;background:#fff;border-radius:8px;"
                + "box-shadow:0 1px 3px rgba(0,0,0,.08);text-align:center}h1{font-size:22px;margin:0 0 12px}"
                + "p{margin:0 0 20px;line-height:1.5}button{background:#15803d;color:#fff;border:0;border-radius:6px;"
                + "padding:12px 28px;font-size:16px;cursor:pointer}button:focus-visible{outline:2px solid #0b4fd6;"
                + "outline-offset:2px}</style></head><body><main><h1>" + HtmlUtils.htmlEscape(title) + "</h1><p>"
                + HtmlUtils.htmlEscape(text) + "</p>" + (extra == null ? "" : extra) + "</main></body></html>";
        return ResponseEntity.status(status)
                .contentType(HTML)
                .cacheControl(CacheControl.noStore())
                .header("X-Robots-Tag", "noindex")
                .body(html);
    }
}
