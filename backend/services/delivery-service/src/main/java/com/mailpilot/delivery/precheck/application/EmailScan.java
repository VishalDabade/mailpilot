package com.mailpilot.delivery.precheck.application;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What an email's HTML holds, for the checks before sending (D-05): its links with their text, its images
 * with their alt text, its words and size. Read with patterns: the HTML comes from the builder or the code
 * editor, and a missed oddity only means a check is not made, never a wrong send.
 */
public record EmailScan(
        List<Link> links, List<Image> images, String text, int htmlBytes, boolean hasUnsubscribe, Set<String> tags) {

    /** A link: its address as written (entities decoded) and the words shown for it. */
    public record Link(String href, String text) {}

    /** An image: its address, its alt text (null without one) and its width or height when tiny. */
    public record Image(String src, String alt, boolean tiny) {}

    /** {@code {{key}}} or {@code {{key | "fallback"}}}, as the sending engine fills them in. */
    public static final Pattern VARIABLE =
            Pattern.compile("\\{\\{\\s*([a-zA-Z][\\w.]*)\\s*(?:\\|\\s*\"([^\"]*)\"\\s*)?}}");

    public static final String UNSUBSCRIBE = "unsubscribe_url";

    private static final Pattern ANCHOR =
            Pattern.compile("<a\\b([^>]*)>(.*?)</a\\s*>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern IMG = Pattern.compile("<img\\b([^>]*)>", Pattern.CASE_INSENSITIVE);
    private static final Pattern RISKY =
            Pattern.compile("<\\s*(script|form|iframe|embed|object|video|audio)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern COMMENT = Pattern.compile("<!--(?!mp:).*?-->", Pattern.DOTALL);

    public static EmailScan of(String html) {
        String h = html == null ? "" : html;
        String body = COMMENT.matcher(h).replaceAll("");
        List<Link> links = new ArrayList<>();
        Matcher a = ANCHOR.matcher(body);
        while (a.find()) {
            String href = attribute(a.group(1), "href");
            if (href != null) {
                links.add(new Link(href.trim(), plain(a.group(2)).trim()));
            }
        }
        List<Image> images = new ArrayList<>();
        Matcher i = IMG.matcher(body);
        while (i.find()) {
            String attrs = i.group(1);
            String src = attribute(attrs, "src");
            if (src != null && !src.isBlank()) {
                images.add(new Image(
                        src.trim(),
                        attribute(attrs, "alt"),
                        tiny(attribute(attrs, "width")) || tiny(attribute(attrs, "height"))));
            }
        }
        Set<String> tags = new LinkedHashSet<>();
        Matcher r = RISKY.matcher(body);
        while (r.find()) {
            tags.add(r.group(1).toLowerCase(Locale.ROOT));
        }
        boolean unsubscribe = false;
        Matcher v = VARIABLE.matcher(h);
        while (v.find() && !unsubscribe) {
            unsubscribe = UNSUBSCRIBE.equals(v.group(1));
        }
        return new EmailScan(
                List.copyOf(links),
                List.copyOf(images),
                plain(h),
                h.getBytes(StandardCharsets.UTF_8).length,
                unsubscribe,
                Set.copyOf(tags));
    }

    /** An attribute's value with entities decoded, or null when the tag does not have it. */
    static String attribute(String attrs, String name) {
        Matcher m = Pattern.compile(
                        "(?:^|\\s)" + name + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", Pattern.CASE_INSENSITIVE)
                .matcher(attrs);
        if (!m.find()) {
            return null;
        }
        String value = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
        return decode(value);
    }

    static String decode(String s) {
        return s.replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&");
    }

    /** The words of some HTML, without styles, comments or tags; empty when there are none. */
    static String plain(String html) {
        String t = html.replaceAll("(?is)<(style|head|title|script)[^>]*>.*?</\\1>", " ")
                .replaceAll("(?is)<!--.*?-->", " ")
                .replaceAll("(?s)<[^>]+>", " ")
                .replace("&nbsp;", " ");
        return decode(t).replaceAll("\\s+", " ").trim();
    }

    /** 1 or 2 pixels: a spacer or a tracking pixel, which needs no alt text. */
    private static boolean tiny(String size) {
        if (size == null) {
            return false;
        }
        String digits = size.replaceAll("[^0-9]", "");
        return !digits.isEmpty() && digits.length() < 3 && Integer.parseInt(digits) <= 2;
    }
}
