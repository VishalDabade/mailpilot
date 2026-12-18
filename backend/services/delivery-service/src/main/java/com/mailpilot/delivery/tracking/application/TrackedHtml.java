package com.mailpilot.delivery.tracking.application;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes an email trackable (T-02). {@link #prepare} numbers the web links of a send's email once and puts a
 * placeholder in their place; after each recipient's email is personalized, {@link #finish} puts that
 * recipient's own click links there and adds the open image. Left alone: mailto, tel and page anchors, the
 * unsubscribe link, links marked {@code data-mp-notrack}, and anything that is not http(s).
 */
public final class TrackedHtml {

    /** The email with placeholders, and its links in number order. */
    public record Prepared(String html, List<String> links) {}

    static final String PLACEHOLDER = "https://mp-track.invalid/c/";
    private static final Pattern ANCHOR = Pattern.compile("(?is)<a\\b[^>]*>");
    private static final Pattern HREF = Pattern.compile("(?is)(\\bhref\\s*=\\s*)([\"'])(.*?)\\2");
    private static final Pattern FILLED = Pattern.compile(Pattern.quote(PLACEHOLDER) + "(\\d+)");
    private static final Pattern BODY_END = Pattern.compile("(?i)</body\\s*>");
    /** Email links are rarely more than this; the rest stay as they are. */
    static final int MAX_LINKS = 500;

    private TrackedHtml() {}

    public static Prepared prepare(String html) {
        if (html == null) {
            return new Prepared(null, List.of());
        }
        Map<String, Integer> numbers = new LinkedHashMap<>();
        Matcher a = ANCHOR.matcher(html);
        StringBuilder out = new StringBuilder();
        while (a.find()) {
            String tag = a.group();
            a.appendReplacement(out, Matcher.quoteReplacement(rewrite(tag, numbers)));
        }
        a.appendTail(out);
        return new Prepared(out.toString(), List.copyOf(numbers.keySet()));
    }

    private static String rewrite(String tag, Map<String, Integer> numbers) {
        if (tag.toLowerCase(Locale.ROOT).contains("data-mp-notrack")) {
            return tag;
        }
        Matcher h = HREF.matcher(tag);
        if (!h.find()) {
            return tag;
        }
        String url = h.group(3).trim().replace("&amp;", "&");
        if (!trackable(url)) {
            return tag;
        }
        Integer n = numbers.get(url);
        if (n == null) {
            if (numbers.size() >= MAX_LINKS) {
                return tag;
            }
            n = numbers.size();
            numbers.put(url, n);
        }
        return tag.substring(0, h.start())
                + h.group(1)
                + h.group(2)
                + PLACEHOLDER
                + n
                + h.group(2)
                + tag.substring(h.end());
    }

    static boolean trackable(String url) {
        String u = url.toLowerCase(Locale.ROOT);
        if (!(u.startsWith("http://") || u.startsWith("https://"))) {
            return false;
        }
        return !u.replace(" ", "").contains("{{unsubscribe_url");
    }

    /**
     * One recipient's finished email: placeholders become {@code clickUrl.apply(n)}, and the open image
     * ({@code openUrl}, null for none) goes just before the end of the body.
     */
    public static String finish(String html, IntFunction<String> clickUrl, String openUrl) {
        String out = html;
        if (clickUrl != null) {
            Matcher m = FILLED.matcher(out);
            StringBuilder b = new StringBuilder();
            while (m.find()) {
                m.appendReplacement(b, Matcher.quoteReplacement(clickUrl.apply(Integer.parseInt(m.group(1)))));
            }
            m.appendTail(b);
            out = b.toString();
        }
        if (openUrl != null) {
            String img = "<img src=\"" + openUrl + "\" width=\"1\" height=\"1\" alt=\"\" border=\"0\""
                    + " style=\"display:block;width:1px;height:1px;border:0;margin:0;padding:0\">";
            Matcher end = BODY_END.matcher(out);
            int at = -1;
            while (end.find()) {
                at = end.start();
            }
            out = at < 0 ? out + img : out.substring(0, at) + img + out.substring(at);
        }
        return out;
    }

    /** The links as numbered (for tests and the send's link list). */
    static List<String> numbered(Prepared p) {
        return new ArrayList<>(p.links());
    }
}
