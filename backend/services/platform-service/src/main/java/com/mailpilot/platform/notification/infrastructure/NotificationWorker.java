package com.mailpilot.platform.notification.infrastructure;

import com.mailpilot.platform.notification.application.EmailSender;
import com.mailpilot.platform.notification.application.NotificationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Sends due notification emails every 15 seconds and clears old notifications each night. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(
        name = "mailpilot.platform.notifications.worker-enabled",
        havingValue = "true",
        matchIfMissing = true)
public class NotificationWorker {

    private final NotificationService notifications;
    private final EmailSender sender;

    public NotificationWorker(NotificationService notifications, EmailSender sender) {
        this.notifications = notifications;
        this.sender = sender;
    }

    @Scheduled(initialDelayString = "PT20S", fixedDelayString = "PT15S")
    public void sendEmails() {
        notifications.sendDue(sender);
    }

    @Scheduled(cron = "${mailpilot.platform.notifications.cleanup-cron:0 45 2 * * *}")
    public void removeOld() {
        notifications.removeOld();
    }
}
