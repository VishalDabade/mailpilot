package com.mailpilot.content.media.api;

import com.mailpilot.content.media.application.MediaService;
import com.mailpilot.content.media.application.MediaViews.PublicFile;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Images as emails and the library load them, without signing in: a wrong signature or an unknown image is
 * 404, telling nothing. Files never change, so browsers and email proxies may keep them for a year.
 */
@RestController
@Tag(name = "Public images", description = "Signed image links for emails")
public class PublicMediaController {

    private final MediaService media;

    public PublicMediaController(MediaService media) {
        this.media = media;
    }

    @GetMapping("/media/{id}/{variant}/{signature}/{name}")
    @Operation(summary = "An image (variant o) or its thumbnail (t) from a signed link; download=true saves it")
    public ResponseEntity<InputStreamResource> get(
            @PathVariable UUID id,
            @PathVariable String variant,
            @PathVariable String signature,
            @PathVariable String name,
            @RequestParam(defaultValue = "false") boolean download) {
        PublicFile file = media.open(id, variant, signature).orElse(null);
        if (file == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .cacheControl(
                        CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .eTag(file.etag())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition(name, download))
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .body(new InputStreamResource(file.content()));
    }

    /** The name is part of the link, not of the signature: only safe characters are kept. */
    static String disposition(String name, boolean download) {
        if (!download) {
            return "inline";
        }
        String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
        if (safe.isBlank() || safe.startsWith(".")) {
            safe = "image" + safe;
        }
        return ContentDisposition.attachment().filename(safe).build().toString();
    }
}
