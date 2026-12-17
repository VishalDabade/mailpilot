package com.mailpilot.audience.contact.infrastructure;

import com.mailpilot.audience.contact.application.ContactService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Each night, removes contacts deleted more than 30 days ago, 500 at a time. */
@Component
@ConditionalOnProperty(name = "mailpilot.audience.purge-enabled", havingValue = "true", matchIfMissing = true)
class DeletedContactPurge {

    private static final Logger log = LoggerFactory.getLogger(DeletedContactPurge.class);

    private final ContactService contacts;

    DeletedContactPurge(ContactService contacts) {
        this.contacts = contacts;
    }

    @Scheduled(cron = "${mailpilot.audience.purge-cron:0 40 3 * * *}")
    void run() {
        int total = 0;
        int removed;
        do {
            removed = contacts.purgeDeleted();
            total += removed;
        } while (removed > 0);
        if (total > 0) {
            log.info("Removed {} contact(s) deleted more than the keeping time ago", total);
        }
    }
}
