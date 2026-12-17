package com.mailpilot.audience.group.infrastructure;

import com.mailpilot.audience.group.application.GroupService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Each night, removes groups deleted more than 30 days ago, 500 at a time. Their contacts stay. */
@Component
@ConditionalOnProperty(name = "mailpilot.audience.purge-enabled", havingValue = "true", matchIfMissing = true)
class DeletedGroupPurge {

    private static final Logger log = LoggerFactory.getLogger(DeletedGroupPurge.class);

    private final GroupService groups;

    DeletedGroupPurge(GroupService groups) {
        this.groups = groups;
    }

    @Scheduled(cron = "${mailpilot.audience.purge-cron:0 40 3 * * *}")
    void run() {
        int total = 0;
        int removed;
        do {
            removed = groups.purgeDeleted();
            total += removed;
        } while (removed > 0);
        if (total > 0) {
            log.info("Removed {} group(s) deleted more than the keeping time ago", total);
        }
    }
}
