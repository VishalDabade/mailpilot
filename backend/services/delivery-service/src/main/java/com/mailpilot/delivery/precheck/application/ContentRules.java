package com.mailpilot.delivery.precheck.application;

import com.mailpilot.delivery.precheck.application.PreSendViews.Group;
import com.mailpilot.delivery.precheck.application.PreSendViews.Item;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The checks before sending that need no network (D-05): the subject and preview text, the email's content,
 * the words spam filters weigh, and the links and images as written. Opening the links is done after, by
 * {@link PreSendCheckService}, on the addresses {@link #webAddresses} gives.
 */
public final class ContentRules {

    /** Phones show about this many characters of a subject. */
    public static final int SUBJECT_SHOWN = 60;

    public static final int GMAIL_CLIP_BYTES = 102 * 1024;
    public static final int MAX_HTML_BYTES = 1_000_000;
    public static final int MAX_LINKS = 60;

    /** Phrases spam filters weigh against an email (lowercase, matched as whole words). */
    static final List<String> SPAM_PHRASES = List.of(
            "100% free",
            "100% satisfied",
            "act now",
            "apply now",
            "as seen on",
            "best price",
            "bitcoin",
            "buy now",
            "casino",
            "cash bonus",
            "click below",
            "click here",
            "congratulations",
            "dear friend",
            "double your",
            "earn money",
            "extra cash",
            "free access",
            "free gift",
            "free money",
            "get paid",
            "guaranteed",
            "limited time",
            "lowest price",
            "make money",
            "million dollars",
            "miracle",
            "no cost",
            "no credit check",
            "no obligation",
            "not spam",
            "once in a lifetime",
            "order now",
            "risk-free",
            "risk free",
            "special promotion",
            "this is not spam",
            "urgent",
            "viagra",
            "weight loss",
            "while supplies last",
            "winner",
            "work from home",
            "you have been selected",
            "you have won",
            "you've won");

    /** Link shorteners: they hide where a link goes, and spammers use them, so filters distrust them. */
    static final Set<String> SHORTENERS = Set.of(
            "bit.ly",
            "bl.ink",
            "buff.ly",
            "cutt.ly",
            "goo.gl",
            "is.gd",
            "ow.ly",
            "rb.gy",
            "rebrand.ly",
            "s.id",
            "shorturl.at",
            "t.co",
            "t.ly",
            "tiny.cc",
            "tinyurl.com");

    private static final Pattern FAKE_REPLY = Pattern.compile("^\\s*(re|fw|fwd)\\s*:", Pattern.CASE_INSENSITIVE);
    private static final Pattern DOMAIN_TEXT =
            Pattern.compile("^(?:https?://)?(?:www\\.)?([a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.[a-z]{2,})(?:[/?#].*)?$");

    private ContentRules() {}

    // ---- subject and preview text

    public static List<Item> subject(String rawSubject, String rawPreview) {
        List<Item> out = new ArrayList<>();
        String subject = shown(rawSubject);
        if (subject.isEmpty()) {
            out.add(Item.fail(Group.SUBJECT, "There is no subject", "Add one under Subject."));
            return out;
        }
        int length = subject.codePointCount(0, subject.length());
        if (length > SUBJECT_SHOWN) {
            out.add(Item.warn(
                    Group.SUBJECT,
                    "The subject is long (" + length + " characters)",
                    "Phones show about " + SUBJECT_SHOWN + "; put the important words first."));
        } else if (length < 6) {
            out.add(Item.warn(
                    Group.SUBJECT, "The subject is very short", "A few words saying what is inside get more opens."));
        }
        if (capitals(subject) > 0.7 && letters(subject) >= 8) {
            out.add(Item.warn(
                    Group.SUBJECT,
                    "The subject is mostly CAPITAL LETTERS",
                    "Spam filters and readers take it as shouting; write it in normal case."));
        }
        long marks = subject.chars().filter(ch -> ch == '!').count();
        if (marks >= 2 || subject.contains("$$") || subject.contains("??")) {
            out.add(Item.warn(
                    Group.SUBJECT,
                    "The subject has several ! or $ or ? marks",
                    "Use at most one; spam filters count them."));
        }
        if (FAKE_REPLY.matcher(subject).find()) {
            out.add(Item.warn(
                    Group.SUBJECT,
                    "The subject starts with Re: or Fwd:",
                    "It pretends to be a reply. Spam filters penalise it, and anti-spam laws forbid misleading"
                            + " subjects."));
        }
        if (emoji(subject) > 2) {
            out.add(Item.warn(Group.SUBJECT, "The subject has many emoji", "One is plenty; some inboxes show boxes."));
        }
        List<String> words = spamPhrases(subject);
        if (!words.isEmpty()) {
            out.add(Item.warn(
                    Group.SUBJECT,
                    "The subject has words spam filters watch for: " + String.join(", ", words),
                    "Say the same thing in plainer words."));
        }
        String preview = shown(rawPreview);
        if (preview.isEmpty()) {
            out.add(Item.warn(
                    Group.SUBJECT,
                    "There is no preview text",
                    "Inboxes show the email's first words beside the subject instead. Add one under Subject."));
        } else if (preview.equalsIgnoreCase(subject)) {
            out.add(Item.warn(
                    Group.SUBJECT,
                    "The preview text repeats the subject",
                    "Use it to add something: it is shown right after the subject."));
        }
        if (out.isEmpty()) {
            out.add(Item.ok(Group.SUBJECT, "The subject and preview text look good"));
        }
        return out;
    }

    // ---- content

    public static List<Item> content(EmailScan s) {
        List<Item> out = new ArrayList<>();
        if (s.htmlBytes() == 0 || s.text().isBlank() && s.images().isEmpty()) {
            out.add(Item.fail(Group.CONTENT, "The email is empty", "Edit the design under Content."));
            return out;
        }
        out.add(
                s.hasUnsubscribe()
                        ? Item.ok(Group.CONTENT, "Has an unsubscribe link")
                        : Item.fail(
                                Group.CONTENT,
                                "There is no unsubscribe link",
                                "Every campaign needs one, by law and for the inbox providers. The Footer block has one."));
        if (s.tags().contains("script")) {
            out.add(Item.fail(Group.CONTENT, "The email contains a script", "Emails may not have scripts; remove it."));
        }
        Set<String> removed = new LinkedHashSet<>(s.tags());
        removed.remove("script");
        if (!removed.isEmpty()) {
            out.add(Item.warn(
                    Group.CONTENT,
                    "The email has parts most inboxes remove: " + String.join(", ", removed),
                    "Use a link or an image that links instead."));
        }
        if (s.htmlBytes() > MAX_HTML_BYTES) {
            out.add(Item.fail(Group.CONTENT, "The email is larger than 1 MB", "Make it smaller to send it."));
        } else if (s.htmlBytes() > GMAIL_CLIP_BYTES) {
            out.add(Item.warn(
                    Group.CONTENT,
                    "The email is " + s.htmlBytes() / 1024 + " KB",
                    "Gmail cuts emails over 102 KB and hides the rest (with the unsubscribe link) behind a link."));
        } else {
            out.add(Item.ok(Group.CONTENT, "Size " + Math.max(1, s.htmlBytes() / 1024) + " KB: Gmail shows all of it"));
        }
        return out;
    }

    // ---- spam filters

    public static List<Item> spam(EmailScan s) {
        List<Item> out = new ArrayList<>();
        String text = s.text();
        long bigImages = s.images().stream().filter(i -> !i.tiny()).count();
        int words = text.isBlank() ? 0 : text.trim().split("\\s+").length;
        if (bigImages > 0 && words < 50) {
            out.add(Item.warn(
                    Group.SPAM,
                    "The email is mostly images (" + words + " words)",
                    "Spam filters cannot read images, and many people do not load them. Add some text: a"
                            + " heading and a few sentences."));
        }
        if (letters(text) >= 200 && capitals(text) > 0.5) {
            out.add(Item.warn(Group.SPAM, "Much of the text is in CAPITAL LETTERS", "Write it in normal case."));
        }
        long marks = text.chars().filter(ch -> ch == '!').count();
        if (marks > 10) {
            out.add(Item.warn(Group.SPAM, "The text has " + marks + " exclamation marks", "Use only a few."));
        }
        List<String> phrases = spamPhrases(text);
        if (phrases.size() >= 3) {
            out.add(Item.warn(
                    Group.SPAM,
                    "The text has words spam filters watch for: " + String.join(", ", phrases),
                    "Each alone is fine; together they add up. Say some of them in plainer words."));
        }
        if (out.isEmpty()) {
            out.add(Item.ok(Group.SPAM, "No common spam signs in the text"));
        }
        return out;
    }

    // ---- links and images as written

    /** Problems seen in the links without opening them. */
    public static List<Item> links(EmailScan s) {
        List<Item> out = new ArrayList<>();
        Set<String> said = new LinkedHashSet<>();
        for (EmailScan.Link l : s.links()) {
            String href = l.href();
            String lower = href.toLowerCase(Locale.ROOT);
            String what = label(l);
            Item item = null;
            if (href.isEmpty() || href.equals("#")) {
                item = Item.fail(Group.LINKS, what + " has no address", "Give it the web address it should open.");
            } else if (lower.startsWith("javascript:")) {
                item = Item.fail(Group.LINKS, what + " runs a script", "Emails cannot run scripts; link to a page.");
            } else if (lower.startsWith("mailto:") || lower.startsWith("tel:") || onlyVariable(href)) {
                continue;
            } else {
                URI uri = web(href);
                if (uri == null) {
                    item = Item.fail(
                            Group.LINKS, what + " is not a web address: " + cut(href), "Use an address like https://…");
                } else {
                    String host = uri.getHost().toLowerCase(Locale.ROOT);
                    if (SHORTENERS.contains(stripWww(host))) {
                        item = Item.warn(
                                Group.LINKS,
                                what + " uses a link shortener (" + host + ")",
                                "Spam filters distrust them because they hide where a link goes. Use the full"
                                        + " address.");
                    } else if (mismatched(l.text(), host)) {
                        item = Item.warn(
                                Group.LINKS,
                                "The link shown as " + cut(l.text()) + " goes to " + host,
                                "A link whose text names another site looks like phishing to spam filters.");
                    }
                }
            }
            if (item != null && said.add(item.title())) {
                out.add(item);
            }
        }
        if (s.links().size() > MAX_LINKS) {
            out.add(Item.warn(
                    Group.LINKS,
                    "The email has " + s.links().size() + " links",
                    "Many links look like spam; keep the ones that matter."));
        }
        return out;
    }

    /** Problems seen in the images without loading them. */
    public static List<Item> images(EmailScan s) {
        List<Item> out = new ArrayList<>();
        int noAlt = 0;
        boolean placeholder = false;
        boolean embedded = false;
        boolean http = false;
        for (EmailScan.Image i : s.images()) {
            String src = i.src().toLowerCase(Locale.ROOT);
            if (src.startsWith("data:image/svg+xml")) {
                placeholder = true;
                continue;
            }
            if (src.startsWith("data:")) {
                embedded = true;
            } else if (src.startsWith("http://")) {
                http = true;
            }
            if (!i.tiny() && (i.alt() == null || i.alt().isBlank())) {
                noAlt++;
            }
        }
        if (placeholder) {
            out.add(Item.warn(
                    Group.IMAGES,
                    "The email still has placeholder images",
                    "Replace them with your own in the design."));
        }
        if (embedded) {
            out.add(Item.warn(
                    Group.IMAGES,
                    "An image is pasted into the email itself",
                    "Gmail and Outlook do not show these. Upload it to the media library instead."));
        }
        if (http) {
            out.add(Item.warn(
                    Group.IMAGES,
                    "An image is loaded over http:// (not secure)",
                    "Some inboxes block it; use its https:// address."));
        }
        if (noAlt > 0) {
            out.add(Item.warn(
                    Group.IMAGES,
                    noAlt == 1 ? "An image has no alt text" : noAlt + " images have no alt text",
                    "People who do not load images, and screen readers, see nothing in their place."));
        }
        return out;
    }

    /**
     * The web addresses to open, each once, with the link or image it belongs to (variables filled with a
     * sample value; addresses that are only a variable, such as the unsubscribe link, are MailPilot's own).
     */
    public static Map<URI, String> webAddresses(EmailScan s, boolean images) {
        Map<URI, String> out = new LinkedHashMap<>();
        if (images) {
            for (EmailScan.Image i : s.images()) {
                if (!onlyVariable(i.src())) {
                    URI uri = web(i.src());
                    if (uri != null) {
                        out.putIfAbsent(
                                uri, i.alt() == null || i.alt().isBlank() ? "An image" : "The image " + quote(i.alt()));
                    }
                }
            }
        } else {
            for (EmailScan.Link l : s.links()) {
                if (!onlyVariable(l.href())) {
                    URI uri = web(l.href());
                    if (uri != null) {
                        out.putIfAbsent(uri, label(l));
                    }
                }
            }
        }
        return out;
    }

    // ---- helpers

    /** An http(s) address with a host, variables filled with a sample; null otherwise. */
    static URI web(String raw) {
        String filled =
                EmailScan.VARIABLE.matcher(raw.trim()).replaceAll("sample").replace(" ", "%20");
        try {
            URI uri = new URI(filled);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if ((scheme.equals("http") || scheme.equals("https")) && uri.getHost() != null) {
                return uri;
            }
        } catch (URISyntaxException e) {
            return null;
        }
        return null;
    }

    static boolean onlyVariable(String href) {
        Matcher m = EmailScan.VARIABLE.matcher(href.trim());
        return m.matches();
    }

    /** The text a contact sees: variables shown as their fallback, or a sample name. */
    private static String shown(String raw) {
        if (raw == null) {
            return "";
        }
        Matcher m = EmailScan.VARIABLE.matcher(raw);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(m.group(2) != null ? m.group(2) : "Alex"));
        }
        m.appendTail(out);
        return out.toString().replaceAll("\\s+", " ").trim();
    }

    static List<String> spamPhrases(String text) {
        String t = " " + text.toLowerCase(Locale.ROOT).replaceAll("[\\s\\u00a0]+", " ") + " ";
        List<String> out = new ArrayList<>();
        for (String p : SPAM_PHRASES) {
            int at = t.indexOf(p);
            while (at >= 0) {
                boolean before = !Character.isLetterOrDigit(t.charAt(at - 1));
                int end = at + p.length();
                boolean after = end >= t.length() || !Character.isLetterOrDigit(t.charAt(end));
                if (before && after) {
                    out.add(p);
                    break;
                }
                at = t.indexOf(p, at + 1);
            }
        }
        return out;
    }

    private static int letters(String s) {
        return (int) s.codePoints().filter(Character::isLetter).count();
    }

    /** The share of letters that are capitals. */
    private static double capitals(String s) {
        int letters = letters(s);
        return letters == 0
                ? 0
                : (double) s.codePoints().filter(Character::isUpperCase).count() / letters;
    }

    private static long emoji(String s) {
        return s.codePoints()
                .filter(cp -> cp >= 0x2190 && Character.getType(cp) == Character.OTHER_SYMBOL)
                .count();
    }

    /** The text names a site (example.com, https://example.com/x) other than the one the link opens. */
    private static boolean mismatched(String text, String host) {
        Matcher m = DOMAIN_TEXT.matcher(text.trim().toLowerCase(Locale.ROOT));
        if (!m.matches()) {
            return false;
        }
        String shown = stripWww(m.group(1));
        String real = stripWww(host);
        return !(real.equals(shown) || real.endsWith("." + shown) || shown.endsWith("." + real));
    }

    private static String stripWww(String host) {
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    static String label(EmailScan.Link l) {
        return l.text().isBlank() ? "A link (" + cut(l.href()) + ")" : "The link " + quote(l.text());
    }

    private static String quote(String s) {
        return "\u201c" + cut(s) + "\u201d";
    }

    static String cut(String s) {
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > 60 ? t.substring(0, 57) + "\u2026" : t;
    }
}
