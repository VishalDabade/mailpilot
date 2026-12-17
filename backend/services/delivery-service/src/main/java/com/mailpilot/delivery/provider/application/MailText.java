package com.mailpilot.delivery.provider.application;

/** The plain-text part of an email, from its HTML. */
public final class MailText {

    private MailText() {}

    /** The text of the HTML, without styles, tags or extra blank lines. */
    public static String of(String html) {
        String t = html.replaceAll("(?is)<(style|head|title)[^>]*>.*?</\\1>", " ")
                .replaceAll("(?is)<!--.*?-->", " ")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</(p|div|h[1-6]|li|tr|table)>", "\n")
                .replaceAll("(?is)<a\\s[^>]*href=\"(https?://[^\"]+)\"[^>]*>(.*?)</a>", "$2 ($1)")
                .replaceAll("(?s)<[^>]+>", " ")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replaceAll("[ \\t\\x0B\\f\\r]+", " ")
                .replaceAll(" *\\n *", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
        return t.isEmpty() ? "This email has no text; view it as HTML." : t;
    }
}
