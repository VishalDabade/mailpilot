package com.mailpilot.delivery.sending.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.delivery.sending.application.SendingEvents.Recipient;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PersonalizerTest {

    private static final UUID VIP = UUID.randomUUID();
    private static final Recipient ANA = new Recipient(
            UUID.randomUUID(),
            "ana@example.com",
            "Ana",
            null,
            null,
            "Acme <Co>",
            "Pune",
            "IN",
            Map.of("plan", "Gold", "trial", true),
            List.of(VIP),
            List.of());

    private static String rule(String json) {
        return "<!--mp:if "
                + Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8))
                + "-->";
    }

    @Test
    void variablesAreFilledInEscapedOrFallBack() {
        String html = "<html><body><p>Hi {{first_name | \"there\"}} {{last_name | \"friend\"}} of {{company}},"
                + " plan {{custom.plan}}, trial {{custom.trial}}, {{custom.missing | \"none\"}}</p>"
                + "<a href=\"{{unsubscribe_url}}\">Unsubscribe</a></body></html>";
        String out = Personalizer.html(html, ANA, "https://mail.example/unsubscribe/abc", "Big news, {{first_name}}");
        assertThat(out)
                .contains("Hi Ana friend of Acme &lt;Co&gt;, plan Gold, trial Yes, none")
                .contains("href=\"https://mail.example/unsubscribe/abc\"")
                .contains("<body><div style=\"display:none")
                .contains("Big news, Ana")
                .doesNotContain("{{");
        assertThat(Personalizer.text("Hello {{first_name}}, {{unsubscribe_url}}!", ANA))
                .isEqualTo("Hello Ana, !");
        assertThat(Personalizer.hasUnsubscribeLink(html)).isTrue();
        assertThat(Personalizer.hasUnsubscribeLink("<p>{{first_name}}</p>")).isFalse();
    }

    @Test
    void rowsShowOrHideByTheirRule() {
        String html = "<p>All</p>"
                + rule("{\"mode\":\"show\",\"subject\":\"tag\",\"id\":\"" + VIP + "\"}") + "<p>VIP</p><!--mp:endif-->"
                + rule("{\"mode\":\"hide\",\"subject\":\"tag\",\"id\":\"" + VIP + "\"}")
                + "<p>Not VIP</p><!--mp:endif-->"
                + rule("{\"mode\":\"show\",\"subject\":\"field\",\"field\":\"city\",\"op\":\"is\",\"value\":\"pune\"}")
                + "<p>Pune</p><!--mp:endif-->"
                + rule("{\"mode\":\"show\",\"subject\":\"field\",\"field\":\"custom.plan\",\"op\":\"isEmpty\"}")
                + "<p>No plan</p><!--mp:endif-->"
                + rule("{\"mode\":\"show\",\"subject\":\"list\",\"id\":\"" + UUID.randomUUID() + "\"}")
                + "<p>On list</p><!--mp:endif-->";
        String out = Personalizer.html(html, ANA, "#", null);
        assertThat(out).contains("<p>All</p>", "<p>VIP</p>", "<p>Pune</p>");
        assertThat(out).doesNotContain("Not VIP", "No plan", "On list", "mp:if");
    }
}
