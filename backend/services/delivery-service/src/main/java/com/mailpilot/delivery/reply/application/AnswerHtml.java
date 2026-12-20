package com.mailpilot.delivery.reply.application;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cleans the HTML of an answer written in the editor: only simple formatting is kept (bold, italic, underline,
 * strike-through, lists, quotes, links, colours, sizes, alignment). Every other tag disappears (its text is
 * kept), the content of script, style and similar tags disappears with it, and of attributes only safe links and
 * a few style properties remain. Tags are closed properly. What comes out is safe to send and to show.
 */
final class AnswerHtml {

    private static final Set<String> KEEP = Set.of(
            "b",
            "strong",
            "i",
            "em",
            "u",
            "s",
            "strike",
            "del",
            "sub",
            "sup",
            "br",
            "p",
            "div",
            "span",
            "ul",
            "ol",
            "li",
            "blockquote",
            "a",
            "font",
            "h1",
            "h2",
            "h3",
            "hr",
            "pre",
            "code");
    private static final Set<String> EMPTY = Set.of("br", "hr");
    /** Dropped with everything inside them. */
    private static final Set<String> DROP = Set.of(
            "script",
            "style",
            "iframe",
            "object",
            "embed",
            "template",
            "noscript",
            "svg",
            "math",
            "head",
            "title",
            "textarea",
            "select",
            "button");

    private static final Set<String> STYLES = Set.of(
            "color",
            "background-color",
            "font-size",
            "font-family",
            "font-weight",
            "font-style",
            "text-decoration",
            "text-align",
            "margin-left",
            "padding-left",
            "border-left",
            "line-height");
    private static final Map<String, String> FONT_SIZES =
            Map.of("1", "10px", "2", "13px", "3", "16px", "4", "18px", "5", "24px", "6", "32px", "7", "48px");

    private static final Pattern TOKEN =
            Pattern.compile("<!--.*?(?:-->|$)|<(/?)([a-zA-Z][a-zA-Z0-9]*)([^>]*)>|<", Pattern.DOTALL);
    private static final Pattern ATTR =
            Pattern.compile("([a-zA-Z_:][-a-zA-Z0-9_:.]*)\\s*(?:=\\s*(\"[^\"]*\"|'[^']*'|[^\\s\"'>]+))?");
    private static final Pattern SAFE_VALUE = Pattern.compile("[#a-zA-Z0-9 ,.%()'\"-]*");
    private static final Pattern URL = Pattern.compile("(?i)^(https?://|mailto:)[^\\s\"'<>]+$");
    private static final int MAX = 200_000;

    private AnswerHtml() {}

    static String clean(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        String in = html.length() > MAX ? html.substring(0, MAX) : html;
        StringBuilder out = new StringBuilder(in.length());
        Deque<String> open = new ArrayDeque<>();
        String dropping = null;
        Matcher m = TOKEN.matcher(in);
        int at = 0;
        while (m.find()) {
            if (dropping == null) {
                text(out, in.substring(at, m.start()));
            }
            at = m.end();
            String name = m.group(2) == null ? null : m.group(2).toLowerCase(Locale.ROOT);
            if (name == null) {
                if (dropping == null && m.group().equals("<")) {
                    out.append("&lt;");
                }
                continue;
            }
            boolean closing = !m.group(1).isEmpty();
            if (dropping != null) {
                if (closing && name.equals(dropping)) {
                    dropping = null;
                }
                continue;
            }
            if (DROP.contains(name)) {
                if (!closing && !m.group(3).trim().endsWith("/")) {
                    dropping = name;
                }
                continue;
            }
            if (!KEEP.contains(name)) {
                continue;
            }
            if (closing) {
                if (open.contains(name)) {
                    while (!open.isEmpty()) {
                        String top = open.pop();
                        out.append("</").append(top).append('>');
                        if (top.equals(name)) {
                            break;
                        }
                    }
                }
            } else {
                String tag = name.equals("font") ? "span" : name;
                out.append('<').append(tag).append(attributes(name, m.group(3))).append('>');
                if (!EMPTY.contains(name)) {
                    open.push(tag);
                }
            }
        }
        if (dropping == null) {
            text(out, in.substring(at));
        }
        while (!open.isEmpty()) {
            out.append("</").append(open.pop()).append('>');
        }
        return out.toString();
    }

    /** Text between tags; a stray ">" is escaped, entities are kept. */
    private static void text(StringBuilder out, String s) {
        out.append(s.replace(">", "&gt;"));
    }

    private static String attributes(String tag, String raw) {
        StringBuilder style = new StringBuilder();
        String href = null;
        Matcher a = ATTR.matcher(raw);
        while (a.find()) {
            String name = a.group(1).toLowerCase(Locale.ROOT);
            String value = unquote(a.group(2));
            switch (name) {
                case "style" -> style.append(style(value));
                case "href" -> {
                    if (tag.equals("a") && URL.matcher(value.trim()).matches()) {
                        href = value.trim();
                    }
                }
                case "color" -> {
                    if (tag.equals("font")) {
                        style.append(style("color:" + value));
                    }
                }
                case "size" -> {
                    if (tag.equals("font") && FONT_SIZES.containsKey(value.trim())) {
                        style.append("font-size:")
                                .append(FONT_SIZES.get(value.trim()))
                                .append(';');
                    }
                }
                case "face" -> {
                    if (tag.equals("font")) {
                        style.append(style("font-family:" + value));
                    }
                }
                default -> {
                    // every other attribute (event handlers, ids, classes, src...) is left out
                }
            }
        }
        StringBuilder out = new StringBuilder();
        if (href != null) {
            out.append(" href=\"").append(escape(href)).append("\" target=\"_blank\" rel=\"noopener noreferrer\"");
        }
        if (!style.isEmpty()) {
            out.append(" style=\"").append(escape(style.toString())).append('"');
        }
        return out.toString();
    }

    /** Only the allowed properties, with plain values (no url(), expression() or escapes). */
    static String style(String css) {
        StringBuilder out = new StringBuilder();
        for (String rule : css.split(";")) {
            int colon = rule.indexOf(':');
            if (colon < 0) {
                continue;
            }
            String prop = rule.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = rule.substring(colon + 1).trim();
            String lower = value.toLowerCase(Locale.ROOT);
            if (STYLES.contains(prop)
                    && !value.isEmpty()
                    && value.length() <= 100
                    && SAFE_VALUE.matcher(value).matches()
                    && !lower.contains("url")
                    && !lower.contains("expression")) {
                out.append(prop).append(':').append(value).append(';');
            }
        }
        return out.toString();
    }

    private static String unquote(String v) {
        if (v == null) {
            return "";
        }
        if (v.length() >= 2 && (v.startsWith("\"") || v.startsWith("'"))) {
            v = v.substring(1, v.length() - 1);
        }
        return v.replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&");
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }
}
