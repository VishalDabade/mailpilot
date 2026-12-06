package com.mailpilot.notification.email.api;

import com.fasterxml.jackson.databind.JsonNode;

/** Reads fields of an inbound event payload. */
final class EventFields {

    private EventFields() {}

    static String required(JsonNode node, String field, String eventType) {
        String v = text(node, field, null);
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException(eventType + " without " + field);
        }
        return v;
    }

    /** A link the email carries: must be http(s) so a payload can't smuggle another scheme. */
    static String link(JsonNode node, String field, String eventType) {
        String url = required(node, field, eventType);
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw new IllegalArgumentException(field + " must be an http(s) URL");
        }
        return url;
    }

    static String text(JsonNode node, String field, String fallback) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? fallback : v.asText();
    }
}
