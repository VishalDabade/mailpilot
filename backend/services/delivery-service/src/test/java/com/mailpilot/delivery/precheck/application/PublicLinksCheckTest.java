package com.mailpilot.delivery.precheck.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.mailpilot.delivery.precheck.application.PreSendViews.Item;
import com.mailpilot.delivery.sender.application.SendingRules;
import com.mailpilot.delivery.sending.application.SendingProperties;
import com.mailpilot.delivery.tracking.application.TrackingService;
import org.junit.jupiter.api.Test;

/** Pre-send warnings for unsubscribe and tracking links contacts cannot reach (T-05). */
class PublicLinksCheckTest {

    private final SendingRules rules = mock(SendingRules.class);
    private final TrackingService tracking = mock(TrackingService.class);
    private final SendingProperties sending = mock(SendingProperties.class);
    private final PublicLinksCheck check = new PublicLinksCheck(rules, tracking, sending);

    @Test
    void warnsAboutLinksContactsCannotReach() {
        when(sending.unsubscribeBaseUrl()).thenReturn("http://localhost:5173/");
        when(rules.trackOpens()).thenReturn(true);
        when(tracking.reachable()).thenReturn(false);
        when(tracking.configuredBase()).thenReturn("http://localhost:5173");
        assertThat(check.check())
                .extracting(Item::title)
                .containsExactly(
                        "Your contacts cannot open the unsubscribe link", "Opens and clicks will not be counted");
        assertThat(check.check().get(0).detail()).contains("UNSUBSCRIBE_BASE_URL");

        when(sending.unsubscribeBaseUrl()).thenReturn("https://mail.example.com");
        when(tracking.reachable()).thenReturn(true);
        assertThat(check.check()).isEmpty();

        when(tracking.reachable()).thenReturn(false);
        when(rules.trackOpens()).thenReturn(false);
        when(rules.trackClicks()).thenReturn(false);
        assertThat(check.check()).as("tracking switched off").isEmpty();
    }
}
