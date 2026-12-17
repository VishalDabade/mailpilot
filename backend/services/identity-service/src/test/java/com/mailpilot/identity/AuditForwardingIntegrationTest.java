package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.common.events.EventHandler;
import com.mailpilot.common.events.http.HttpEventForwarder;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

/** identity-service sends its audit events to the audit log in platform-service (F-05). */
class AuditForwardingIntegrationTest extends IdentityIntegrationTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void auditEventsArePushedToPlatformService() {
        Map<String, HttpEventForwarder> forwarders = context.getBeansOfType(HttpEventForwarder.class);
        assertThat(forwarders).containsKey("httpEventForwarder-platform-audit");
        EventHandler forwarder = forwarders.get("httpEventForwarder-platform-audit");
        assertThat(forwarder.name()).isEqualTo("http:platform-audit");
        assertThat(forwarder.handles("audit.entity.changed.v1")).isTrue();
        assertThat(forwarder.handles("identity.user.password-changed.v1")).isFalse();
    }
}
