package com.mailpilot.campaign.campaign.application;

import com.mailpilot.campaign.campaign.application.CampaignViews.CampaignView;
import com.mailpilot.campaign.campaign.domain.Campaign;
import com.mailpilot.campaign.campaign.domain.CampaignRepository;
import com.mailpilot.campaign.campaign.domain.CampaignStatus;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The dashboard's campaigns (T-04): how many there are in each status, the next scheduled ones, the drafts
 * and failed ones changed last, and recent sending activity. Archived campaigns are left out; with an OWN
 * view permission, only one's own campaigns count.
 */
@Service
public class CampaignOverview {

    /** How many of each list are shown. */
    public static final int SHOWN = 5;

    /** Sending activity: campaigns that are or were being sent. */
    static final List<CampaignStatus> ACTIVITY = List.of(
            CampaignStatus.PROCESSING,
            CampaignStatus.SENDING,
            CampaignStatus.PAUSED,
            CampaignStatus.SENT,
            CampaignStatus.CANCELLED);

    /**
     * @param byStatus every status, in order, with its count (zero included)
     * @param recent campaigns that are or were being sent, changed last first
     */
    public record Overview(
            long total,
            Map<String, Long> byStatus,
            List<CampaignView> scheduled,
            List<CampaignView> drafts,
            List<CampaignView> failed,
            List<CampaignView> recent) {}

    private final CampaignRepository campaigns;

    public CampaignOverview(CampaignRepository campaigns) {
        this.campaigns = campaigns;
    }

    @Transactional(readOnly = true)
    public Overview overview() {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        long total = 0;
        for (CampaignStatus s : CampaignStatus.values()) {
            long n = campaigns.count(visible().and(in(List.of(s))));
            byStatus.put(s.name(), n);
            total += n;
        }
        return new Overview(
                total,
                byStatus,
                top(List.of(CampaignStatus.SCHEDULED), Sort.by("scheduledAt").ascending()),
                top(List.of(CampaignStatus.DRAFT), Sort.by("updatedAt").descending()),
                top(List.of(CampaignStatus.FAILED), Sort.by("updatedAt").descending()),
                top(ACTIVITY, Sort.by("updatedAt").descending()));
    }

    private List<CampaignView> top(List<CampaignStatus> statuses, Sort sort) {
        return campaigns
                .findAll(visible().and(in(statuses)), PageRequest.of(0, SHOWN, sort.and(Sort.by("id"))))
                .map(CampaignService::view)
                .getContent();
    }

    /** Not archived, and one's own only with an OWN view permission. */
    private static Specification<Campaign> visible() {
        List<Specification<Campaign>> parts = new ArrayList<>();
        parts.add((root, cq, cb) -> cb.isNull(root.get("archivedAt")));
        CampaignService.ownerFilter(CampaignService.VIEW)
                .ifPresent(me -> parts.add((root, cq, cb) -> cb.equal(root.get("createdBy"), me)));
        return Specification.allOf(parts);
    }

    private static Specification<Campaign> in(List<CampaignStatus> statuses) {
        return (root, cq, cb) -> root.get("status").in(statuses);
    }
}
