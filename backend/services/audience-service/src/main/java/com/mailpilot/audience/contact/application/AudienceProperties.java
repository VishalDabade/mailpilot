package com.mailpilot.audience.contact.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param deletedKeptFor how long deleted contacts can be restored before they are removed for good
 * @param maxCustomFields the most custom fields there may be
 * @param importRows the most data rows one import may have
 */
@ConfigurationProperties("mailpilot.audience")
public record AudienceProperties(Duration deletedKeptFor, Integer maxCustomFields, Integer importRows) {

    public AudienceProperties {
        deletedKeptFor = deletedKeptFor == null ? Duration.ofDays(30) : deletedKeptFor;
        maxCustomFields = maxCustomFields == null ? 100 : maxCustomFields;
        importRows = importRows == null ? 1_000_000 : importRows;
    }
}
