package com.mailpilot.delivery.precheck.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The checks before sending a campaign (D-05). */
public final class PreSendViews {

    private PreSendViews() {}

    /** The groups the checks are shown in, in this order. */
    public enum Group {
        SUBJECT,
        SENDER,
        CONTENT,
        LINKS,
        IMAGES,
        SPAM
    }

    /** OK; WARN: worth fixing, sending is still allowed; FAIL: fix before sending. */
    public enum Level {
        OK,
        WARN,
        FAIL
    }

    /** What to check: the email as saved, with its subject, preview text and sender. */
    public record Input(String html, String subject, String previewText, UUID senderId) {}

    public record Item(Group group, Level level, String title, String detail) {

        public static Item ok(Group g, String title) {
            return new Item(g, Level.OK, title, null);
        }

        public static Item warn(Group g, String title, String detail) {
            return new Item(g, Level.WARN, title, detail);
        }

        public static Item fail(Group g, String title, String detail) {
            return new Item(g, Level.FAIL, title, detail);
        }
    }

    /**
     * @param verdict READY (nothing to fix), WARNINGS (can be sent; worth a look) or BLOCKED (fix the failures
     *     first)
     * @param linksChecked how many different web addresses were opened
     */
    public record Report(
            String verdict, int failures, int warnings, int linksChecked, Instant checkedAt, List<Item> items) {}
}
