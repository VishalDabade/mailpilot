package com.mailpilot.delivery.tracking.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.delivery.sending.application.PersonalizedLinks;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrackingPartsTest {

    private final TrackingTokens tokens = new TrackingTokens("a-test-secret-of-some-length");

    @Test
    void tokensNameTheEmailAndLinkAndCannotBeChanged() {
        UUID id = UUID.randomUUID();
        String open = tokens.open(id);
        String click = tokens.click(id, 7);
        assertThat(open).hasSize(40).matches("[A-Za-z0-9_-]+");
        assertThat(tokens.read(open)).contains(new TrackingTokens.Tracked(id, null));
        assertThat(tokens.read(click)).contains(new TrackingTokens.Tracked(id, 7));

        char[] changed = click.toCharArray();
        changed[20] = changed[20] == 'A' ? 'B' : 'A';
        assertThat(tokens.read(new String(changed))).isEmpty();
        assertThat(tokens.read("short")).isEmpty();
        assertThat(tokens.read(null)).isEmpty();
        assertThat(new TrackingTokens("another-secret-of-some-length").read(click))
                .as("signed with another secret")
                .isEmpty();
    }

    @Test
    void onlyWebLinksAreTrackedAndTheOpenImageGoesAtTheEnd() {
        String html = "<html><body>"
                + "<a href=\"https://shop.example/sale?a=1&amp;u={{email}}\">Sale</a>"
                + "<a class=\"b\" href='https://shop.example/sale?a=1&u={{email}}'>Again</a>"
                + "<a href=\"HTTP://Other.example/x\">Other</a>"
                + "<a href=\"mailto:hi@shop.example\">Mail</a><a href=\"tel:+1\">Call</a><a href=\"#top\">Top</a>"
                + "<a href=\"{{unsubscribe_url}}\">Unsubscribe</a>"
                + "<a href=\"https://shop.example/terms\" data-mp-notrack>Terms</a>"
                + "<a name=\"x\">no link</a></body></html>";
        TrackedHtml.Prepared p = TrackedHtml.prepare(html);
        assertThat(p.links()).containsExactly("https://shop.example/sale?a=1&u={{email}}", "HTTP://Other.example/x");
        assertThat(p.html())
                .contains("href=\"" + TrackedHtml.PLACEHOLDER + "0\"")
                .contains("href='" + TrackedHtml.PLACEHOLDER + "0'")
                .contains("href=\"" + TrackedHtml.PLACEHOLDER + "1\"")
                .contains("mailto:hi@shop.example", "tel:+1", "#top", "{{unsubscribe_url}}")
                .contains("https://shop.example/terms");

        String done = TrackedHtml.finish(p.html(), n -> "https://t.example/c/" + n, "https://t.example/o/x");
        assertThat(done)
                .contains("href=\"https://t.example/c/0\"", "href='https://t.example/c/0'", "https://t.example/c/1")
                .doesNotContain(TrackedHtml.PLACEHOLDER)
                .contains("<img src=\"https://t.example/o/x\" width=\"1\" height=\"1\" alt=\"\"")
                .endsWith("</body></html>");
        assertThat(TrackedHtml.finish("<p>no body</p>", null, "https://t.example/o/y"))
                .startsWith("<p>no body</p><img src=\"https://t.example/o/y\"");
        assertThat(TrackedHtml.finish(p.html(), n -> "x", null)).doesNotContain("<img");
    }

    @Test
    void variablesInALinkAreFilledInForTheRecipientWhenClicked() {
        String ana = "{\"contactId\":\"" + UUID.randomUUID() + "\",\"email\":\"ana+news@example.com\","
                + "\"firstName\":\"Ana María\",\"custom\":{\"plan\":\"gold\"}}";
        assertThat(PersonalizedLinks.fill("https://shop.example/?u={{email}}&n={{first_name}}", ana))
                .isEqualTo("https://shop.example/?u=ana%2Bnews%40example.com&n=Ana+Mar%C3%ADa");
        assertThat(PersonalizedLinks.fill("https://shop.example/{{custom.plan}}/{{city | \"all\"}}", ana))
                .isEqualTo("https://shop.example/gold/all");
        assertThat(PersonalizedLinks.fill("https://shop.example/plain", ana)).isEqualTo("https://shop.example/plain");
    }

    @Test
    void userAgentsTellDevicesBrowsersAndMachines() {
        UserAgents.Agent chrome = UserAgents.parse(
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36");
        assertThat(chrome).isEqualTo(new UserAgents.Agent("Desktop", "Windows", "Chrome", false, false));
        UserAgents.Agent iphone = UserAgents.parse("Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X)"
                + " AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1");
        assertThat(iphone.device()).isEqualTo("Mobile");
        assertThat(iphone.os()).isEqualTo("iOS");
        assertThat(iphone.browser()).isEqualTo("Safari");
        assertThat(UserAgents.parse("Mozilla/5.0 (Linux; Android 14; SM-X710) AppleWebKit/537.36 (KHTML, like Gecko)"
                                + " Chrome/131.0 Safari/537.36")
                        .device())
                .isEqualTo("Tablet");
        assertThat(UserAgents.parse("Microsoft Office/16.0 (Windows NT 10.0; Microsoft Outlook 16.0.17928)")
                        .browser())
                .isEqualTo("Outlook");

        UserAgents.Agent gmail = UserAgents.parse(
                "Mozilla/5.0 (Windows NT 5.1; rv:11.0) Gecko Firefox/11.0" + " (via ggpht.com GoogleImageProxy)");
        assertThat(gmail.proxy()).isTrue();
        assertThat(gmail.machine())
                .as("a person opened it through Gmail's proxy")
                .isFalse();
        assertThat(UserAgents.parse("Mozilla/5.0").machine())
                .as("Apple Mail Privacy Protection")
                .isTrue();
        assertThat(UserAgents.parse("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15"
                                + " (KHTML, like Gecko)")
                        .machine())
                .isTrue();
        assertThat(UserAgents.parse("Barracuda Sentinel (EE)").machine()).isTrue();
        assertThat(UserAgents.parse("python-requests/2.32").machine()).isTrue();
        assertThat(UserAgents.parse(null).machine()).isTrue();
    }
}
