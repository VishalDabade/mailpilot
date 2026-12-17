package com.mailpilot.campaign.campaign.domain;

/** The eight statuses of module.md 8. D-03 makes drafts; sending (D-04) and scheduling (D-06) use the rest. */
public enum CampaignStatus {
    DRAFT,
    SCHEDULED,
    PROCESSING,
    SENDING,
    SENT,
    PAUSED,
    CANCELLED,
    FAILED
}
