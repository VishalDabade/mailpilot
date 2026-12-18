package com.mailpilot.delivery.sender.application;

import com.mailpilot.delivery.sender.domain.DeliverySetting;
import com.mailpilot.delivery.sender.domain.DeliverySettingRepository;
import com.mailpilot.delivery.sender.domain.SenderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The organization's sending rules. Domain verification is optional by default: any address the email
 * provider accepts can be a sender. Made required, only senders on verified domains can be added and send.
 */
@Service
public class SendingRules {

    /**
     * @param requireVerifiedDomain only senders on verified domains can be added and send
     * @param sendersAffected senders that could not send if verification were required now
     * @param trackOpens campaign emails may carry an open image (T-02)
     * @param trackClicks campaign links may go through click tracking (T-02)
     */
    public record RulesView(
            boolean requireVerifiedDomain,
            long sendersAffected,
            boolean trackOpens,
            boolean trackClicks,
            long version) {}

    private final DeliverySettingRepository settings;
    private final SenderRepository senders;

    public SendingRules(DeliverySettingRepository settings, SenderRepository senders) {
        this.settings = settings;
        this.senders = senders;
    }

    @Transactional(readOnly = true)
    public boolean requireVerifiedDomain() {
        return settings.findById(DeliverySetting.THE_ONE)
                .map(DeliverySetting::isRequireVerifiedDomain)
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public boolean trackOpens() {
        return settings.findById(DeliverySetting.THE_ONE)
                .map(DeliverySetting::isTrackOpens)
                .orElse(true);
    }

    @Transactional(readOnly = true)
    public boolean trackClicks() {
        return settings.findById(DeliverySetting.THE_ONE)
                .map(DeliverySetting::isTrackClicks)
                .orElse(true);
    }

    @Transactional(readOnly = true)
    public RulesView get() {
        DeliverySetting s = settings.findById(DeliverySetting.THE_ONE).orElse(null);
        return view(s);
    }

    @Transactional
    public RulesView change(Boolean requireVerifiedDomain, Boolean trackOpens, Boolean trackClicks) {
        DeliverySetting s = settings.findById(DeliverySetting.THE_ONE).orElseGet(DeliverySetting::defaults);
        if (requireVerifiedDomain != null) {
            s.requireVerifiedDomain(requireVerifiedDomain);
        }
        s.tracking(
                trackOpens == null ? s.isTrackOpens() : trackOpens,
                trackClicks == null ? s.isTrackClicks() : trackClicks);
        return view(settings.saveAndFlush(s));
    }

    private RulesView view(DeliverySetting s) {
        return new RulesView(
                s != null && s.isRequireVerifiedDomain(),
                senders.countNotOnVerifiedDomain(),
                s == null || s.isTrackOpens(),
                s == null || s.isTrackClicks(),
                s == null || s.getVersion() == null ? 0 : s.getVersion());
    }
}
