package com.mailpilot.identity.account.infrastructure;

import com.mailpilot.identity.account.application.InvitationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Each hour, tells inviters about invitations that ran out unused (F-06). */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(
        name = "mailpilot.identity.invitation-expiry-notice.enabled",
        havingValue = "true",
        matchIfMissing = true)
public class InvitationExpiryNotice {

    private final InvitationService invitations;

    public InvitationExpiryNotice(InvitationService invitations) {
        this.invitations = invitations;
    }

    @Scheduled(initialDelayString = "PT2M", fixedDelayString = "PT1H")
    public void run() {
        invitations.noticeExpired();
    }
}
