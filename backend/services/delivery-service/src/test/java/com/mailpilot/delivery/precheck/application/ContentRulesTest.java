package com.mailpilot.delivery.precheck.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.delivery.precheck.application.PreSendViews.Item;
import com.mailpilot.delivery.precheck.application.PreSendViews.Level;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ContentRulesTest {

    private static final String FOOTER = "<p><a href=\"{{unsubscribe_url}}\">Unsubscribe</a></p>";
    private static final String WORDS =
            "<p>" + "Our spring update has news about the product and the team. ".repeat(10) + "</p>";

    private static List<String> titles(List<Item> items, Level level) {
        return items.stream().filter(i -> i.level() == level).map(Item::title).toList();
    }

    @Test
    void aGoodSubjectPasses() {
        List<Item> items = ContentRules.subject("Your {{first_name}} spring update", "Three things we built");
        assertThat(items).extracting(Item::level).containsOnly(Level.OK);
    }

    @Test
    void subjectProblemsAreWarnedAbout() {
        assertThat(titles(ContentRules.subject(null, null), Level.FAIL)).containsExactly("There is no subject");
        List<String> warnings =
                titles(ContentRules.subject("RE: FREE MONEY FOR YOU!!! ACT NOW, WINNER", "x"), Level.WARN);
        assertThat(warnings)
                .anyMatch(t -> t.contains("CAPITAL"))
                .anyMatch(t -> t.contains("several !"))
                .anyMatch(t -> t.contains("Re: or Fwd:"))
                .anyMatch(t -> t.contains("free money") && t.contains("act now") && t.contains("winner"));
        assertThat(titles(ContentRules.subject("a".repeat(70), "p"), Level.WARN))
                .containsExactly("The subject is long (70 characters)");
        assertThat(titles(ContentRules.subject("Hello there friend", null), Level.WARN))
                .containsExactly("There is no preview text");
        assertThat(titles(ContentRules.subject("Hello there friend", "hello there friend"), Level.WARN))
                .containsExactly("The preview text repeats the subject");
    }

    @Test
    void spamPhrasesAreWholeWords() {
        assertThat(ContentRules.spamPhrases("The winners' cup")).isEmpty();
        assertThat(ContentRules.spamPhrases("And the winner is")).containsExactly("winner");
        assertThat(ContentRules.spamPhrases("Clickhere")).isEmpty();
    }

    @Test
    void contentNeedsAnUnsubscribeLinkAndNoScript() {
        EmailScan ok = EmailScan.of(WORDS + FOOTER);
        assertThat(ContentRules.content(ok)).extracting(Item::level).containsOnly(Level.OK);

        EmailScan bad = EmailScan.of(WORDS + "<script>x()</script><iframe src=\"https://x.test\"></iframe>");
        List<Item> items = ContentRules.content(bad);
        assertThat(titles(items, Level.FAIL))
                .containsExactly("There is no unsubscribe link", "The email contains a script");
        assertThat(titles(items, Level.WARN)).containsExactly("The email has parts most inboxes remove: iframe");

        assertThat(titles(ContentRules.content(EmailScan.of("  ")), Level.FAIL)).containsExactly("The email is empty");
        EmailScan big = EmailScan.of(WORDS + FOOTER + "<!-- x -->" + "<p>a</p>".repeat(15_000));
        assertThat(titles(ContentRules.content(big), Level.WARN)).anyMatch(t -> t.endsWith("KB"));
    }

    @Test
    void anEmailThatIsOneBigImageIsFlagged() {
        EmailScan s = EmailScan.of("<img src=\"https://cdn.test/a.png\" alt=\"Sale\">" + FOOTER);
        assertThat(titles(ContentRules.spam(s), Level.WARN)).anyMatch(t -> t.startsWith("The email is mostly images"));
        assertThat(titles(ContentRules.spam(EmailScan.of(WORDS)), Level.OK)).hasSize(1);
    }

    @Test
    void linksAreCheckedAsWritten() {
        EmailScan s = EmailScan.of("<a href=\"#\">Shop</a>"
                + "<a href=\"javascript:alert(1)\">Run</a>"
                + "<a href=\"https://bit.ly/abc\">Deal</a>"
                + "<a href=\"https://evil.test/login\">www.mybank.com</a>"
                + "<a href=\"https://shop.example.com/x\">example.com</a>"
                + "<a href=\"mailto:hi@example.com\">Mail</a>"
                + "<a href=\"{{unsubscribe_url}}\">Unsubscribe</a>"
                + "<a href=\"ftp://files.test/x\">File</a>");
        List<Item> items = ContentRules.links(s);
        assertThat(titles(items, Level.FAIL))
                .containsExactly(
                        "The link \u201cShop\u201d has no address",
                        "The link \u201cRun\u201d runs a script",
                        "The link \u201cFile\u201d is not a web address: ftp://files.test/x");
        assertThat(titles(items, Level.WARN))
                .containsExactly(
                        "The link \u201cDeal\u201d uses a link shortener (bit.ly)",
                        "The link shown as www.mybank.com goes to evil.test");
    }

    @Test
    void webAddressesFillVariablesAndSkipMailPilotsOwn() {
        EmailScan s = EmailScan.of(
                "<a href=\"https://shop.test/?u={{contact.id}}&amp;x=1\">Shop</a>"
                        + "<a href=\"https://shop.test/?u={{contact.id}}&amp;x=1\">Again</a>"
                        + "<a href=\"{{unsubscribe_url}}\">Unsubscribe</a>"
                        + "<img src=\"https://cdn.test/logo.png\" alt=\"Logo\"><img src=\"https://cdn.test/p.gif\" width=\"1\">");
        Map<URI, String> links = ContentRules.webAddresses(s, false);
        assertThat(links).containsOnlyKeys(URI.create("https://shop.test/?u=sample&x=1"));
        assertThat(links.values()).containsExactly("The link \u201cShop\u201d");
        assertThat(ContentRules.webAddresses(s, true))
                .containsOnlyKeys(URI.create("https://cdn.test/logo.png"), URI.create("https://cdn.test/p.gif"));
    }

    @Test
    void imagesAreCheckedAsWritten() {
        EmailScan s = EmailScan.of("<img src=\"data:image/svg+xml;base64,AAA\">"
                + "<img src=\"http://cdn.test/a.png\" alt=\"\">"
                + "<img src=\"https://cdn.test/b.png\">"
                + "<img src=\"https://cdn.test/pixel.gif\" width=\"1\" height=\"1\">"
                + "<img src=\"https://cdn.test/c.png\" alt=\"Our team\">");
        assertThat(titles(ContentRules.images(s), Level.WARN))
                .containsExactly(
                        "The email still has placeholder images",
                        "An image is loaded over http:// (not secure)",
                        "2 images have no alt text");
    }
}
