package com.mailpilot.content.media.infrastructure;

import com.mailpilot.content.media.application.MediaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Each night, removes images deleted more than 30 days ago, with their files, 200 at a time. */
@Component
@ConditionalOnProperty(name = "mailpilot.content.purge-enabled", havingValue = "true", matchIfMissing = true)
class DeletedMediaPurge {

    private static final Logger log = LoggerFactory.getLogger(DeletedMediaPurge.class);

    private final MediaService media;

    DeletedMediaPurge(MediaService media) {
        this.media = media;
    }

    @Scheduled(cron = "${mailpilot.content.purge-cron:0 50 3 * * *}")
    void run() {
        int total = 0;
        int removed;
        do {
            removed = media.purgeDeleted();
            total += removed;
        } while (removed > 0);
        if (total > 0) {
            log.info("Removed {} image(s) deleted more than the keeping time ago", total);
        }
    }
}
