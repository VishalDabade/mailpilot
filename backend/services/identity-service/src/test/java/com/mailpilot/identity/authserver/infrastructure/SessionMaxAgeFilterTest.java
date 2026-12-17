package com.mailpilot.identity.authserver.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;

class SessionMaxAgeFilterTest {

    private static MockHttpSession aged(Duration age) throws Exception {
        MockHttpSession session = new MockHttpSession();
        Clock later =
                Clock.fixed(Instant.ofEpochMilli(session.getCreationTime()).plus(age), ZoneOffset.UTC);
        var props = new IdentityProperties(
                "http://id", Duration.ofMinutes(15), Duration.ofDays(30), null, List.of(), List.of(), null, null);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(session);
        new SessionMaxAgeFilter(props, later).doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        return session;
    }

    @Test
    void aSessionEndsAfterThirtyDays() throws Exception {
        assertThat(aged(Duration.ofDays(29)).isInvalid()).isFalse();
        assertThat(aged(Duration.ofDays(30).plusSeconds(1)).isInvalid()).isTrue();
    }
}
