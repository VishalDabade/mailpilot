package com.mailpilot.campaign.campaign.infrastructure;

import com.mailpilot.campaign.campaign.application.CampaignService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Sends scheduled campaigns when their time comes (D-06): looks every half minute. */
@Component
@ConditionalOnProperty(name = "mailpilot.campaign.scheduler-enabled", havingValue = "true", matchIfMissing = true)
class ScheduledSends {

    private static final Logger LOG = LoggerFactory.getLogger(ScheduledSends.class);

    private final CampaignService campaigns;

    ScheduledSends(CampaignService campaigns) {
        this.campaigns = campaigns;
    }

    @Scheduled(fixedDelayString = "${mailpilot.campaign.scheduler-ms:30000}", initialDelay = 15_000)
    void run() {
        try {
            int sent = campaigns.dispatchDue();
            if (sent > 0) {
                LOG.info("Sent {} scheduled campaign(s)", sent);
            }
        } catch (RuntimeException e) {
            LOG.warn("Scheduled campaigns could not be sent this time", e);
        }
    }
}
