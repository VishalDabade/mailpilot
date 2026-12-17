package com.mailpilot.content.media.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param publicUrl where image links start: the address the gateway serves {@code /media/**} on
 * @param linkSecret signs image links; changing it breaks the images of emails already sent
 * @param deletedKeptFor how long a deleted image still loads and can be restored
 */
@ConfigurationProperties("mailpilot.content.media")
public record MediaProperties(String publicUrl, String linkSecret, Duration deletedKeptFor) {

    public MediaProperties {
        publicUrl =
                publicUrl == null || publicUrl.isBlank() ? "http://localhost:5173" : publicUrl.replaceAll("/+$", "");
        if (linkSecret == null || linkSecret.length() < 16) {
            throw new IllegalArgumentException("mailpilot.content.media.link-secret must have at least 16 characters");
        }
        deletedKeptFor = deletedKeptFor == null ? Duration.ofDays(30) : deletedKeptFor;
    }
}
