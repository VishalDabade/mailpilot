package com.mailpilot.platform.notification.application;

import com.mailpilot.platform.notification.domain.Notification.Message;
import com.mailpilot.platform.notification.domain.NotificationCatalog.Kind;
import com.mailpilot.platform.settings.application.PreferenceService;
import com.mailpilot.platform.settings.application.SettingsViews.Display;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Writes a kind's texts for one person: {@code {param}} filled from the request, moments in time in
 * that person's own time zone and formats (F-04). Unknown placeholders stay visible, never blank.
 */
@Component
class NotificationTexts {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-zA-Z][a-zA-Z0-9]*)}");

    private final PreferenceService preferences;

    NotificationTexts(PreferenceService preferences) {
        this.preferences = preferences;
    }

    Message write(Kind kind, UUID recipient, Map<String, String> params, String link) {
        Display display = preferences.of(recipient).effective();
        return new Message(
                kind.code(),
                kind.category().name(),
                cut(fill(kind.title(), params, display), 300),
                cut(fill(kind.body(), params, display), 2000),
                safeLink(link));
    }

    static String fill(String template, Map<String, String> params, Display display) {
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String value = params.get(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(value == null ? m.group() : show(value, display)));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** An ISO moment ("2026-12-14T08:00:00Z") as the person reads times; anything else as it is. */
    static String show(String value, Display display) {
        if (value.length() < 20 || !value.endsWith("Z")) {
            return value;
        }
        try {
            Instant at = Instant.parse(value);
            Locale locale = Locale.forLanguageTag(display.language());
            DateTimeFormatter format = DateTimeFormatter.ofPattern(
                            datePattern(display.dateFormat()) + ", "
                                    + ("H24".equals(display.timeFormat()) ? "HH:mm" : "h:mm a"),
                            locale)
                    .withZone(ZoneId.of(display.timeZone()));
            return format.format(at) + " (" + display.timeZone() + ")";
        } catch (DateTimeParseException | IllegalArgumentException e) {
            return value;
        }
    }

    private static String datePattern(String format) {
        return switch (format) {
            case "MM_DD_YYYY" -> "MM/dd/yyyy";
            case "YYYY_MM_DD" -> "yyyy-MM-dd";
            case "DD_MMM_YYYY" -> "dd MMM yyyy";
            default -> "dd-MM-yyyy";
        };
    }

    /** Only paths inside the app; a full address from a request is dropped (no open redirects). */
    static String safeLink(String link) {
        if (link == null || !link.startsWith("/") || link.startsWith("//") || link.length() > 500) {
            return null;
        }
        return link;
    }

    private static String cut(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }
}
