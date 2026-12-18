package com.mailpilot.delivery.bounce.application;

import com.mailpilot.delivery.bounce.domain.BounceKind;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Says what kind of bounce a refusal is (T-01), from its enhanced status code (RFC 3463: 5.1.1…) when it
 * has one, else from its SMTP code and words. When unsure it says SOFT: an address is never suppressed on a
 * guess.
 */
public final class BounceClassifier {

    private static final Pattern ENHANCED = Pattern.compile("(?<![\\d.])([245])\\.(\\d{1,3})\\.(\\d{1,3})(?![\\d.])");
    private static final Pattern BASIC = Pattern.compile("(?<!\\d)([245]\\d\\d)(?![\\d.])");

    private static final List<String> BLOCKED_WORDS = List.of(
            "spam",
            "blocked",
            "blacklist",
            "blocklist",
            "block list",
            "listed at",
            "listed on",
            "reputation",
            "policy",
            "rejected due to",
            "not allowed",
            "access denied",
            "spf",
            "dmarc",
            "dkim",
            "unauthenticated",
            "authentication",
            "content rejected",
            "message rejected",
            "suspicious",
            "phish",
            "virus",
            "malware");
    private static final List<String> HARD_WORDS = List.of(
            "user unknown",
            "unknown user",
            "unknown recipient",
            "no such user",
            "no such recipient",
            "no such address",
            "does not exist",
            "doesn't exist",
            "not exist",
            "invalid recipient",
            "invalid address",
            "recipient rejected",
            "recipient address rejected",
            "address rejected",
            "mailbox unavailable",
            "mailbox not found",
            "no mailbox",
            "unrouteable",
            "unroutable",
            "account disabled",
            "account has been disabled",
            "account is disabled",
            "host not found",
            "domain not found",
            "no mx",
            "nxdomain");
    private static final List<String> SOFT_WORDS = List.of(
            "mailbox full",
            "mailbox is full",
            "quota",
            "insufficient storage",
            "temporarily",
            "temporary",
            "try again",
            "greylist",
            "graylist",
            "rate limit",
            "too many");

    private BounceClassifier() {}

    /**
     * @param status the DSN Status field (5.1.1), or null
     * @param diagnostic the server's words (550 5.1.1 User unknown), or null
     */
    public static BounceKind classify(String status, String diagnostic) {
        String text = ((status == null ? "" : status) + " " + (diagnostic == null ? "" : diagnostic))
                .toLowerCase(Locale.ROOT);
        Matcher e = ENHANCED.matcher(text);
        if (e.find()) {
            int cls = Integer.parseInt(e.group(1));
            int subject = Integer.parseInt(e.group(2));
            int detail = Integer.parseInt(e.group(3));
            if (cls == 2) {
                return null; // delivered: not a bounce
            }
            if (cls == 4) {
                return BounceKind.SOFT;
            }
            if (subject == 7) {
                return BounceKind.BLOCKED;
            }
            if (subject == 1) {
                return BounceKind.HARD;
            }
            if (subject == 2) {
                return detail == 1 ? BounceKind.HARD : BounceKind.SOFT; // 5.2.1 disabled; 5.2.2 full
            }
            if (subject == 4 && detail == 4) {
                return BounceKind.HARD; // unable to route: the domain has no mail server
            }
            return words(text, BounceKind.HARD);
        }
        Matcher b = BASIC.matcher(text);
        if (b.find()) {
            int code = Integer.parseInt(b.group(1));
            if (code < 400) {
                return null;
            }
            if (code < 500) {
                return BounceKind.SOFT;
            }
            return words(text, code == 554 ? BounceKind.BLOCKED : BounceKind.HARD);
        }
        return words(text, BounceKind.SOFT);
    }

    private static BounceKind words(String text, BounceKind otherwise) {
        if (contains(text, BLOCKED_WORDS)) {
            return BounceKind.BLOCKED;
        }
        if (contains(text, SOFT_WORDS)) {
            return BounceKind.SOFT;
        }
        if (contains(text, HARD_WORDS)) {
            return BounceKind.HARD;
        }
        return otherwise;
    }

    private static boolean contains(String text, List<String> words) {
        return words.stream().anyMatch(text::contains);
    }

    /** The enhanced status code in some text (5.1.1), or the SMTP code (550), or null. */
    public static String code(String text) {
        if (text == null) {
            return null;
        }
        Matcher e = ENHANCED.matcher(text);
        if (e.find()) {
            return e.group();
        }
        Matcher b = BASIC.matcher(text);
        return b.find() ? b.group() : null;
    }
}
