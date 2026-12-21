package com.mailpilot.delivery.reply.application;

import com.mailpilot.delivery.reply.application.ReplyViews.Design;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cleans an email template used in an answer. Unlike {@link AnswerHtml} it keeps the design: tables, images,
 * inline styles, the style sheet and the conditional comments Outlook needs. Whatever could run or send data
 * (scripts, event handlers, frames, forms, other link schemes) is dropped.
 */
final class DesignHtml {

    static final int MAX = 1_000_000;

    private static final Set<String> KEEP = Set.of(
            "a",
            "address",
            "b",
            "big",
            "blockquote",
            "br",
            "caption",
            "center",
            "code",
            "col",
            "colgroup",
            "dd",
            "del",
            "div",
            "dl",
            "dt",
            "em",
            "figcaption",
            "figure",
            "font",
            "footer",
            "h1",
            "h2",
            "h3",
            "h4",
            "h5",
            "h6",
            "header",
            "hr",
            "i",
            "img",
            "li",
            "main",
            "ol",
            "p",
            "pre",
            "s",
            "section",
            "small",
            "span",
            "strike",
            "strong",
            "sub",
            "sup",
            "table",
            "tbody",
            "td",
            "tfoot",
            "th",
            "thead",
            "tr",
            "u",
            "ul");
    private static final Set<String> EMPTY = Set.of("br", "col", "hr", "img");
    /** Dropped with everything inside them. */
    private static final Set<String> DROP = Set.of(
            "script",
            "style",
            "iframe",
            "object",
            "template",
            "noscript",
            "svg",
            "math",
            "head",
            "title",
            "textarea",
            "select",
            "button",
            "video",
            "audio");

    private static final Set<String> PLAIN_ATTRIBUTES = Set.of(
            "align",
            "alt",
            "bgcolor",
            "border",
            "cellpadding",
            "cellspacing",
            "class",
            "color",
            "colspan",
            "dir",
            "face",
            "height",
            "id",
            "lang",
            "nowrap",
            "role",
            "rowspan",
            "size",
            "title",
            "valign",
            "width");

    private static final Pattern TOKEN = Pattern.compile(
            "<!--.*?(?:-->|$)|<(/?)([a-zA-Z][a-zA-Z0-9]*)((?:\"[^\"]*\"|'[^']*'|[^'\">]++)*+)>|<", Pattern.DOTALL);
    private static final Pattern ATTR =
            Pattern.compile("([a-zA-Z_:][-a-zA-Z0-9_:.]*)\\s*(?:=\\s*(\"[^\"]*\"|'[^']*'|[^\\s\"'>]+))?");
    private static final Pattern BODY =
            Pattern.compile("(?is)<body((?:\"[^\"]*\"|'[^']*'|[^'\">]++)*+)>(.*?)(?:</body\\s*>|$)");
    private static final Pattern STYLE_TAG = Pattern.compile("(?is)<style[^>]*>(.*?)</style\\s*>");
    private static final Pattern LINK = Pattern.compile("(?i)^(https?://|mailto:|tel:|#)[^\\s\"'<>]*$");
    private static final Pattern IMAGE =
            Pattern.compile("(?i)^(https?://[^\\s\"'<>]+|data:image/(png|jpe?g|gif|webp);base64,[a-z0-9+/=\\s]+)$");
    private static final Pattern UNSAFE_CSS =
            Pattern.compile("(?i)expression\\s*\\(|javascript\\s*:|behaviou?r\\s*:|-moz-binding|\\\\");

    /** Outlook's conditional comments: hidden from everything else. */
    private static final Pattern FOR_OUTLOOK =
            Pattern.compile("<!--\\[if [\\w\\s!|&().]+]>(.*)<!\\[endif]-->", Pattern.DOTALL);

    private static final Pattern NOT_FOR_OUTLOOK =
            Pattern.compile("<!--\\[if [\\w\\s!|&().]+]><!-->|<!--<!\\[endif]-->");
    private static final Pattern UNSAFE_COMMENT = Pattern.compile(
            "(?i)<\\s*/?\\s*(script|iframe|object|embed|form|input|meta|link|base)|javascript\\s*:|\\son\\w+\\s*=|expression\\s*\\(");
    private static final Pattern HIDDEN_BLOCK = Pattern.compile("(?s)<!--\\[if (?!!)[^\\]]*]>.*?<!\\[endif]-->");
    private static final Pattern COMMENT = Pattern.compile("(?s)<!--.*?-->");

    private DesignHtml() {}

    /** A whole email document as a part of an answer: its style sheet, and its body as one block. */
    static Design fromDocument(String document) {
        String doc = document == null ? "" : document;
        StringBuilder css = new StringBuilder();
        Matcher style = STYLE_TAG.matcher(
                COMMENT.matcher(HIDDEN_BLOCK.matcher(doc).replaceAll("")).replaceAll(""));
        while (style.find()) {
            css.append(style.group(1).strip()).append('\n');
        }
        Matcher body = BODY.matcher(doc);
        String inner = doc;
        String look = "";
        if (body.find()) {
            inner = body.group(2);
            look = attributes("div", body.group(1));
        }
        return new Design(css(css.toString()), html("<div" + look + ">" + inner + "</div>"));
    }

    /** What the editor sends back, cleaned again; null when there is nothing in it. */
    static Design clean(Design d) {
        if (d == null || d.html() == null || d.html().isBlank()) {
            return null;
        }
        return new Design(css(d.css()), html(d.html()));
    }

    /** A style sheet that cannot leave its style element or run anything. */
    static String css(String raw) {
        return raw == null
                ? ""
                : UNSAFE_CSS.matcher(raw.replace("<", "")).replaceAll("").strip();
    }

    static String html(String in) {
        StringBuilder out = new StringBuilder(in.length());
        Deque<String> open = new ArrayDeque<>();
        String dropping = null;
        Matcher m = TOKEN.matcher(in);
        int at = 0;
        while (m.find()) {
            if (dropping == null) {
                out.append(in.substring(at, m.start()).replace(">", "&gt;"));
            }
            at = m.end();
            String name = m.group(2) == null ? null : m.group(2).toLowerCase(Locale.ROOT);
            boolean closing = name != null && !m.group(1).isEmpty();
            if (dropping != null) {
                if (closing && name.equals(dropping)) {
                    dropping = null;
                }
            } else if (name == null) {
                out.append(m.group().equals("<") ? "&lt;" : comment(m.group()));
            } else if (DROP.contains(name)) {
                dropping = closing || m.group(3).endsWith("/") ? null : name;
            } else if (KEEP.contains(name)) {
                if (closing) {
                    close(name, open, out);
                } else {
                    out.append('<')
                            .append(name)
                            .append(attributes(name, m.group(3)))
                            .append('>');
                    if (!EMPTY.contains(name)) {
                        open.push(name);
                    }
                }
            }
        }
        if (dropping == null) {
            out.append(in.substring(at).replace(">", "&gt;"));
        }
        while (!open.isEmpty()) {
            out.append("</").append(open.pop()).append('>');
        }
        return out.toString();
    }

    private static void close(String name, Deque<String> open, StringBuilder out) {
        if (!open.contains(name)) {
            return;
        }
        String top;
        do {
            top = open.pop();
            out.append("</").append(top).append('>');
        } while (!top.equals(name));
    }

    /** Only the conditional comments that lay the email out in Outlook. */
    private static String comment(String c) {
        if (NOT_FOR_OUTLOOK.matcher(c).matches()) {
            return c;
        }
        Matcher m = FOR_OUTLOOK.matcher(c);
        return m.matches() && !UNSAFE_COMMENT.matcher(m.group(1)).find() ? c : "";
    }

    private static String attributes(String tag, String raw) {
        StringBuilder out = new StringBuilder();
        Matcher a = ATTR.matcher(raw);
        while (a.find()) {
            String name = a.group(1).toLowerCase(Locale.ROOT);
            String value = unquote(a.group(2));
            if (name.equals("style")) {
                value = style(value);
            } else if (name.equals("href")) {
                value = tag.equals("a") && LINK.matcher(value.trim()).matches() ? value.trim() : "";
            } else if (name.equals("src")) {
                value = tag.equals("img") && IMAGE.matcher(value.trim()).matches() ? value.trim() : "";
            } else if (name.equals("background")) {
                value = IMAGE.matcher(value.trim()).matches() ? value.trim() : "";
            } else if (!PLAIN_ATTRIBUTES.contains(name)) {
                continue;
            }
            if (!value.isEmpty() || name.equals("alt")) {
                out.append(' ').append(name).append("=\"").append(escape(value)).append('"');
            }
        }
        if (tag.equals("a") && out.indexOf(" href=\"") >= 0) {
            out.append(" target=\"_blank\" rel=\"noopener noreferrer\"");
        }
        return out.toString();
    }

    private static String style(String css) {
        return UNSAFE_CSS.matcher(css).find() || css.contains("<") ? "" : css.strip();
    }

    private static String unquote(String v) {
        if (v == null) {
            return "";
        }
        String s = v.length() >= 2 && (v.startsWith("\"") || v.startsWith("'")) ? v.substring(1, v.length() - 1) : v;
        return s.replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&");
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }
}
