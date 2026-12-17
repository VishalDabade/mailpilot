package com.mailpilot.identity.account.infrastructure;

import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventHandler;
import com.mailpilot.identity.account.application.AccountNotifications;
import com.mailpilot.identity.account.application.AccountService;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Tells people their password changed (F-06), from the password-changed event both ways of changing
 * it publish. The email about it is sent by identity-service itself, as before; this adds the in-app
 * notice.
 */
@Component
class PasswordChangedNotice implements EventHandler {

    private final AccountNotifications notifications;

    PasswordChangedNotice(AccountNotifications notifications) {
        this.notifications = notifications;
    }

    @Override
    public String name() {
        return "notify-password-changed";
    }

    @Override
    public boolean handles(String eventType) {
        return AccountService.PASSWORD_CHANGED_EVENT.equals(eventType);
    }

    @Override
    public void handle(EventEnvelope event) {
        notifications.passwordChanged(
                UUID.fromString(event.data().path("userId").asText()),
                event.data().path("how").asText("CHANGED"));
    }
}
