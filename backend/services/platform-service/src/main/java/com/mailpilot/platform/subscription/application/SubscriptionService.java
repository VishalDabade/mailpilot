package com.mailpilot.platform.subscription.application;

import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.platform.plan.domain.PlanLimit;
import com.mailpilot.platform.plan.domain.PlanMetric;
import com.mailpilot.platform.subscription.domain.Subscription;
import com.mailpilot.platform.subscription.domain.SubscriptionRepository;
import com.mailpilot.platform.subscription.domain.SubscriptionStatus;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The current tenant's subscription and plan limits (module 5.1, 5.6 entitlements). */
@Service
public class SubscriptionService {

    static final Set<SubscriptionStatus> OPEN = EnumSet.of(
            SubscriptionStatus.TRIALING,
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.PAST_DUE,
            SubscriptionStatus.GRACE);

    private final SubscriptionRepository subscriptions;

    public SubscriptionService(SubscriptionRepository subscriptions) {
        this.subscriptions = subscriptions;
    }

    public record LimitView(String metric, long limit, String enforcement) {}

    public record SubscriptionView(
            String planCode,
            String planName,
            String status,
            Instant currentPeriodStart,
            Instant currentPeriodEnd,
            boolean cancelAtPeriodEnd,
            List<LimitView> limits) {}

    @Transactional(readOnly = true)
    public SubscriptionView current() {
        Subscription s = open().orElseThrow(() -> new NotFoundException("No active subscription."));
        List<LimitView> limits = s.getPlan().getLimits().stream()
                .sorted(Comparator.comparing(PlanLimit::getMetric))
                .map(l -> new LimitView(
                        l.getMetric().name(),
                        l.getLimitValue(),
                        l.getEnforcement().name()))
                .toList();
        return new SubscriptionView(
                s.getPlan().getCode(),
                s.getPlan().getName(),
                s.getStatus().name(),
                s.getCurrentPeriodStart(),
                s.getCurrentPeriodEnd(),
                s.isCancelAtPeriodEnd(),
                limits);
    }

    /** The HARD limit for a metric on the current plan; empty when unlimited or only SOFT. */
    @Transactional(readOnly = true)
    public Optional<Long> hardLimit(PlanMetric metric) {
        return open().flatMap(s -> s.getPlan().limit(metric))
                .filter(l -> l.getEnforcement() == PlanLimit.Enforcement.HARD)
                .map(PlanLimit::getLimitValue);
    }

    private Optional<Subscription> open() {
        return subscriptions.findFirstByStatusIn(OPEN);
    }
}
