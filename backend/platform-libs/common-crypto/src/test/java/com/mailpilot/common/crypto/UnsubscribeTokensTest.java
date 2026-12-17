package com.mailpilot.common.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class UnsubscribeTokensTest {

    private final UnsubscribeTokens tokens = new UnsubscribeTokens("a-secret-of-enough-length");

    @Test
    void tokensRoundTripAndCannotBeChanged() {
        UUID contact = UUID.randomUUID();
        UUID campaign = UUID.randomUUID();
        String t = tokens.create(contact, campaign);
        assertThat(t).matches("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+");
        assertThat(tokens.read(t)).contains(new UnsubscribeTokens.Unsubscribe(contact, campaign));

        String other = tokens.create(UUID.randomUUID(), campaign);
        String forged = other.substring(0, other.indexOf('.')) + t.substring(t.indexOf('.'));
        assertThat(tokens.read(forged)).isEmpty();
        assertThat(new UnsubscribeTokens("another-secret-value").read(t)).isEmpty();
        assertThat(tokens.read("nonsense")).isEmpty();
        assertThat(tokens.read("abc.def")).isEmpty();
        assertThat(tokens.read(null)).isEmpty();
        assertThatThrownBy(() -> new UnsubscribeTokens("short")).isInstanceOf(IllegalArgumentException.class);
    }
}
