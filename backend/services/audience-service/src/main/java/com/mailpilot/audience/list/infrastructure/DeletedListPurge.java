package com.mailpilot.audience.list.infrastructure;

import com.mailpilot.audience.list.application.ListService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Each night, removes lists deleted more than 30 days ago, 500 at a time. Their contacts stay. */
@Component
@ConditionalOnProperty(name = "mailpilot.audience.purge-enabled", havingValue = "true", matchIfMissing = true)
class DeletedListPurge {

    private static final Logger log = LoggerFactory.getLogger(DeletedListPurge.class);

    private final ListService lists;

    DeletedListPurge(ListService lists) {
        this.lists = lists;
    }

    @Scheduled(cron = "${mailpilot.audience.purge-cron:0 40 3 * * *}")
    void run() {
        int total = 0;
        int removed;
        do {
            removed = lists.purgeDeleted();
            total += removed;
        } while (removed > 0);
        if (total > 0) {
            log.info("Removed {} list(s) deleted more than the keeping time ago", total);
        }
    }
}
