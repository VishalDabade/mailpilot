package com.mailpilot.delivery.sender.infrastructure;

import com.mailpilot.delivery.sender.application.DomainService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Each day, checks the DNS records of every sending domain again (records can be removed or changed). */
@Component
@ConditionalOnProperty(name = "mailpilot.delivery.domain-recheck-enabled", havingValue = "true", matchIfMissing = true)
class DomainRecheck {

    private static final Logger LOG = LoggerFactory.getLogger(DomainRecheck.class);

    private final DomainService domains;

    DomainRecheck(DomainService domains) {
        this.domains = domains;
    }

    @Scheduled(cron = "${mailpilot.delivery.domain-recheck-cron:0 20 4 * * *}")
    void run() {
        int checked = domains.checkAll();
        if (checked > 0) {
            LOG.info("Checked the DNS records of {} sending domain(s)", checked);
        }
    }
}
