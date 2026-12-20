package com.mailpilot.delivery.sending.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.delivery.sending.application.SendingEvents.Recipient;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One contact's email (D-04), the same way the builder previews it (personalize.ts): rows whose rule does
 * not match the contact are left out, {@code {{variables}}} are filled in (or their fallback) and
 * {@code {{unsubscribe_url}}} becomes the contact's own link.
 */
final class Personalizer {

    static final String UNSUBSCRIBE = "unsubscribe_url";
    static final Pattern VARIABLE = Pattern.compile("\\{\\{\\s*([a-zA-Z][\\w.]*)\\s*(?:\\|\\s*\"([^\"]*)\"\\s*)?}}");
    private static final Pattern RULE_BLOCK =
            Pattern.compile("<!--mp:if ([A-Za-z0-9_-]+)-->([\\s\\S]*?)<!--mp:endif-->");
    private static final Pattern BODY = Pattern.compile("(?i)<body[^>]*>");
    private static final ObjectMapper JSON = new ObjectMapper();

    private Personalizer() {}

    /** The HTML for this contact, with the preview text as the hidden first line. */
    static String html(String html, Recipient c, String unsubscribeUrl, String previewText) {
        String shown = rules(html, c);
        Matcher m = VARIABLE.matcher(shown);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String key = m.group(1);
            String value = key.equals(UNSUBSCRIBE) ? unsubscribeUrl : escape(orFallback(value(c, key), m.group(2)));
            m.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        m.appendTail(out);
        return withPreheader(out.toString(), previewText == null ? null : text(previewText, c));
    }

    /** A subject or preview text for this contact (plain text, nothing escaped). */
    static String text(String text, Recipient c) {
        if (text == null) {
            return null;
        }
        Matcher m = VARIABLE.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String key = m.group(1);
            String value = key.equals(UNSUBSCRIBE) ? "" : orFallback(value(c, key), m.group(2));
            m.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        m.appendTail(out);
        return out.toString().replaceAll("\\s+", " ").trim();
    }

    static boolean hasUnsubscribeLink(String html) {
        Matcher m = VARIABLE.matcher(html);
        while (m.find()) {
            if (UNSUBSCRIBE.equals(m.group(1))) {
                return true;
            }
        }
        return false;
    }

    private static String rules(String html, Recipient c) {
        Matcher m = RULE_BLOCK.matcher(html);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            JsonNode rule = decode(m.group(1));
            boolean show = rule == null || matches(rule, c);
            m.appendReplacement(out, Matcher.quoteReplacement(show ? m.group(2) : ""));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static JsonNode decode(String code) {
        try {
            JsonNode r = JSON.readTree(new String(Base64.getUrlDecoder().decode(code), StandardCharsets.UTF_8));
            String mode = r.path("mode").asText();
            return mode.equals("show") || mode.equals("hide") ? r : null;
        } catch (IllegalArgumentException | JsonProcessingException damaged) {
            // a damaged rule shows its block, as if it had no rule: the email is never left half rendered
            return null;
        }
    }

    static boolean matches(JsonNode r, Recipient c) {
        String subject = r.path("subject").asText();
        boolean hit;
        if (subject.equals("tag")) {
            hit = contains(c.tags(), r.path("id").asText());
        } else if (subject.equals("list")) {
            hit = contains(c.lists(), r.path("id").asText());
        } else {
            String v = value(c, r.path("field").asText()).trim();
            String want = r.path("value").asText("").trim().toLowerCase(Locale.ROOT);
            hit = switch (r.path("op").asText("is")) {
                case "isNot" -> !v.toLowerCase(Locale.ROOT).equals(want);
                case "contains" -> v.toLowerCase(Locale.ROOT).contains(want);
                case "isEmpty" -> v.isEmpty();
                case "isNotEmpty" -> !v.isEmpty();
                default -> v.toLowerCase(Locale.ROOT).equals(want);
            };
        }
        return r.path("mode").asText().equals("show") == hit;
    }

    private static boolean contains(List<UUID> ids, String id) {
        return ids != null && ids.stream().anyMatch(x -> x.toString().equalsIgnoreCase(id));
    }

    /** A contact's value for a variable, as text; empty when they have none. */
    static String value(Recipient c, String key) {
        if (key.startsWith("custom.")) {
            Map<String, Object> custom = c.custom() == null ? Map.of() : c.custom();
            Object v = custom.get(key.substring("custom.".length()));
            if (v == null) {
                return "";
            }
            if (v instanceof Boolean b) {
                return b ? "Yes" : "No";
            }
            return String.valueOf(v);
        }
        String v =
                switch (key) {
                    case "first_name" -> c.firstName();
                    case "last_name" -> c.lastName();
                    case "email" -> c.email();
                    case "phone" -> c.phone();
                    case "company" -> c.company();
                    case "city" -> c.city();
                    case "country" -> c.country();
                    default -> null;
                };
        return v == null ? "" : v;
    }

    private static String orFallback(String value, String fallback) {
        return value.isEmpty() && fallback != null ? fallback : value;
    }

    static String escape(String text) {
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    /** The preview text as a hidden first line: mail programs show it after the subject. */
    static String withPreheader(String html, String preview) {
        if (preview == null || preview.isBlank()) {
            return html;
        }
        String div = "<div style=\"display:none;font-size:1px;line-height:1px;max-height:0;max-width:0;opacity:0;"
                + "overflow:hidden;mso-hide:all\">" + escape(preview)
                + "&#8199;&#65279;&#847;&#8199;&#65279;&#847;</div>";
        Matcher m = BODY.matcher(html);
        return m.find() ? html.substring(0, m.end()) + div + html.substring(m.end()) : div + html;
    }
}
