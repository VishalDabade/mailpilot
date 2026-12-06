package com.mailpilot.platform.plan.application;

import com.mailpilot.platform.plan.domain.Plan;
import com.mailpilot.platform.plan.domain.PlanLimit;
import com.mailpilot.platform.plan.domain.PlanRepository;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Plans tenants can see (module 1.3 public plans). */
@Service
public class PlanCatalogService {

    private final PlanRepository plans;

    public PlanCatalogService(PlanRepository plans) {
        this.plans = plans;
    }

    public record PlanView(
            String code,
            String name,
            String tier,
            BigDecimal price,
            String currency,
            String billingInterval,
            Integer trialDays,
            List<String> limits) {}

    @Transactional(readOnly = true)
    public List<PlanView> publicPlans() {
        return plans.findByPublicPlanTrueAndStatusOrderByPriceAsc("ACTIVE").stream()
                .map(PlanCatalogService::view)
                .toList();
    }

    static PlanView view(Plan p) {
        List<String> limits = p.getLimits().stream()
                .sorted(Comparator.comparing(PlanLimit::getMetric))
                .map(l -> l.getMetric() + "=" + l.getLimitValue())
                .toList();
        return new PlanView(
                p.getCode(),
                p.getName(),
                p.getTier(),
                p.getPrice(),
                p.getCurrency(),
                p.getBillingInterval(),
                p.getTrialLengthDays(),
                limits);
    }
}
