package com.mailpilot.platform.admin.application;

import com.mailpilot.common.audit.AuditRecorder;
import com.mailpilot.common.tenant.guard.SqlTenantGuard;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.platform.plan.domain.Plan;
import com.mailpilot.platform.plan.domain.PlanFeatures;
import com.mailpilot.platform.plan.domain.PlanLimit;
import com.mailpilot.platform.plan.domain.PlanMetric;
import com.mailpilot.platform.plan.domain.PlanRepository;
import com.mailpilot.platform.subscription.application.EntitlementsPublisher;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.Currency;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Plans and their limits and features, as operators manage them (module 1.3). */
@Service
public class PlanAdministration {

    static final Set<String> TIERS = Set.of("TRIAL", "STARTER", "GROWTH", "PRO", "ENTERPRISE");
    static final Set<String> INTERVALS = Set.of("MONTHLY", "YEARLY");
    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{1,31}");

    private final PlanRepository plans;
    private final JdbcClient jdbc;
    private final AuditRecorder audit;
    private final EntitlementsPublisher entitlements;

    public PlanAdministration(
            PlanRepository plans, JdbcClient jdbc, AuditRecorder audit, EntitlementsPublisher entitlements) {
        this.entitlements = entitlements;
        this.plans = plans;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public record LimitView(String metric, long value, String enforcement) {}

    public record PlanDetail(
            UUID id,
            String code,
            String name,
            String description,
            String tier,
            String status,
            String billingInterval,
            BigDecimal price,
            String currency,
            Integer trialDays,
            boolean publicPlan,
            List<LimitView> limits,
            Map<String, Boolean> features,
            long subscriptions,
            Instant updatedAt,
            Long version) {}

    /** What the console sends; {@code code} is used only on create. */
    public record PlanInput(
            String code,
            String name,
            String description,
            String tier,
            String billingInterval,
            BigDecimal price,
            String currency,
            Integer trialDays,
            boolean publicPlan,
            List<LimitView> limits,
            Map<String, Boolean> features) {}

    public record Catalogue(
            List<String> tiers, List<String> intervals, List<String> metrics, Map<String, String> features) {}

    public Catalogue catalogue() {
        return new Catalogue(
                List.of("TRIAL", "STARTER", "GROWTH", "PRO", "ENTERPRISE"),
                List.of("MONTHLY", "YEARLY"),
                java.util.Arrays.stream(PlanMetric.values()).map(Enum::name).toList(),
                PlanFeatures.CATALOGUE);
    }

    @Transactional(readOnly = true)
    public List<PlanDetail> list() {
        return plans.findAllByOrderByStatusAscPriceAsc().stream()
                .map(this::detail)
                .toList();
    }

    @Transactional(readOnly = true)
    public PlanDetail get(UUID id) {
        return detail(plan(id));
    }

    @Transactional
    public PlanDetail create(PlanInput in) {
        String code = in.code() == null ? "" : in.code().strip().toUpperCase(Locale.ROOT);
        if (!CODE.matcher(code).matches()) {
            throw new BadRequestException(
                    ErrorCodes.VALIDATION_FAILED,
                    "Use 2 to 32 capital letters, digits or underscores for the code, starting with a letter.");
        }
        if (plans.existsByCode(code)) {
            throw new ConflictException(ErrorCodes.CONFLICT, "A plan with this code already exists.");
        }
        Plan p = plans.save(Plan.create(code, terms(in)));
        audit.record("platform.plan.created", "Plan", p.getId(), Map.of("code", code));
        return detail(p);
    }

    @Transactional
    public PlanDetail update(UUID id, PlanInput in) {
        Plan p = plan(id);
        p.update(terms(in));
        plans.flush();
        audit.record("platform.plan.updated", "Plan", id, Map.of("code", p.getCode()));
        // Companies on the plan get the new limits and features at once.
        entitlements.publishForPlan(p);
        return detail(p);
    }

    @Transactional
    public PlanDetail archive(UUID id) {
        Plan p = plan(id);
        if (Plan.TRIAL.equals(p.getCode())) {
            throw new ConflictException(
                    ErrorCodes.CONFLICT, "The free trial plan is used for every new sign-up; it cannot be archived.");
        }
        p.archive();
        audit.record("platform.plan.archived", "Plan", id, Map.of("code", p.getCode()));
        return detail(p);
    }

    @Transactional
    public PlanDetail restore(UUID id) {
        Plan p = plan(id);
        p.restore();
        audit.record("platform.plan.restored", "Plan", id, Map.of("code", p.getCode()));
        return detail(p);
    }

    // ---- internals -----------------------------------------------------------------------------------

    private Plan plan(UUID id) {
        return plans.findById(id).orElseThrow(() -> new NotFoundException("Plan not found."));
    }

    static Plan.Terms terms(PlanInput in) {
        String name = in.name() == null ? "" : in.name().strip();
        if (name.isEmpty() || name.length() > 100) {
            throw invalid("Give the plan a name of up to 100 characters.");
        }
        if (in.description() != null && in.description().length() > 500) {
            throw invalid("Keep the description to 500 characters.");
        }
        String tier = upper(in.tier());
        if (!TIERS.contains(tier)) {
            throw invalid("Choose a tier.");
        }
        boolean trial = Plan.TRIAL.equals(tier);
        String interval = trial ? null : upper(in.billingInterval());
        if (!trial && !INTERVALS.contains(interval)) {
            throw invalid("Choose monthly or yearly billing.");
        }
        BigDecimal price = in.price() == null ? BigDecimal.ZERO : in.price();
        if (price.signum() < 0 || price.scale() > 2 || price.compareTo(new BigDecimal("10000000")) >= 0) {
            throw invalid("Enter a price of 0 or more, with at most 2 decimals.");
        }
        if (trial && price.signum() != 0) {
            throw invalid("A trial plan is free.");
        }
        String currency = upper(in.currency());
        try {
            Currency.getInstance(currency);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw invalid("Enter a 3-letter currency code, such as INR.");
        }
        Integer trialDays = in.trialDays();
        if (trial && (trialDays == null || trialDays < 1 || trialDays > 90)) {
            throw invalid("A trial lasts 1 to 90 days.");
        }
        if (!trial && trialDays != null && (trialDays < 0 || trialDays > 90)) {
            throw invalid("Trial days must be 0 to 90.");
        }
        Set<PlanLimit> limits = new HashSet<>();
        Set<PlanMetric> seen = new HashSet<>();
        for (LimitView l : in.limits() == null ? List.<LimitView>of() : in.limits()) {
            PlanMetric metric;
            PlanLimit.Enforcement enforcement;
            try {
                metric = PlanMetric.valueOf(upper(l.metric()));
                enforcement = PlanLimit.Enforcement.valueOf(l.enforcement() == null ? "HARD" : upper(l.enforcement()));
            } catch (IllegalArgumentException | NullPointerException e) {
                throw invalid("Unknown limit or enforcement: " + l.metric());
            }
            if (!seen.add(metric)) {
                throw invalid("Each limit can be set once: " + metric);
            }
            if (l.value() < 0) {
                throw invalid("Limits cannot be negative: " + metric);
            }
            limits.add(new PlanLimit(metric, l.value(), enforcement));
        }
        Map<String, Boolean> features = new LinkedHashMap<>();
        if (in.features() != null) {
            in.features().forEach((code, on) -> {
                if (!PlanFeatures.CATALOGUE.containsKey(code)) {
                    throw invalid("Unknown feature: " + code);
                }
                features.put(code, Boolean.TRUE.equals(on));
            });
        }
        return new Plan.Terms(
                name,
                in.description(),
                tier,
                interval,
                price,
                currency,
                trial ? trialDays : nullIfZero(trialDays),
                in.publicPlan(),
                limits,
                features);
    }

    private PlanDetail detail(Plan p) {
        List<LimitView> limits = p.getLimits().stream()
                .sorted(Comparator.comparing(PlanLimit::getMetric))
                .map(l -> new LimitView(
                        l.getMetric().name(),
                        l.getLimitValue(),
                        l.getEnforcement().name()))
                .toList();
        return new PlanDetail(
                p.getId(),
                p.getCode(),
                p.getName(),
                p.getDescription(),
                p.getTier(),
                p.getStatus(),
                p.getBillingInterval(),
                p.getPrice(),
                p.getCurrency(),
                p.getTrialLengthDays(),
                p.isPublicPlan(),
                limits,
                new TreeMap<>(p.getFeatures()),
                openSubscriptions(p.getId()),
                p.getUpdatedAt(),
                p.getVersion());
    }

    private static Integer nullIfZero(Integer v) {
        return v == null || v == 0 ? null : v;
    }

    /** Companies currently on the plan, across all companies (audited platform read). */
    private long openSubscriptions(UUID planId) {
        try (SqlTenantGuard.Scope ignored = SqlTenantGuard.platformScope("platform console: plan usage")) {
            return jdbc.sql("SELECT COUNT(*) FROM subscription WHERE plan_id = ? AND open_key = 1")
                    .param(UuidBytes.toBytes(planId))
                    .query(Long.class)
                    .single();
        }
    }

    private static String upper(String s) {
        return s == null ? null : s.strip().toUpperCase(Locale.ROOT);
    }

    private static BadRequestException invalid(String message) {
        return new BadRequestException(ErrorCodes.VALIDATION_FAILED, message);
    }
}
