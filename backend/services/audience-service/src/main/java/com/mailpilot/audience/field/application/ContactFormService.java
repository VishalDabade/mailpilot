package com.mailpilot.audience.field.application;

import com.mailpilot.audience.field.domain.CustomField;
import com.mailpilot.audience.field.domain.CustomFieldRepository;
import com.mailpilot.audience.field.domain.StandardFormField;
import com.mailpilot.audience.field.domain.StandardFormFieldRepository;
import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.audit.event.AuditAction;
import com.mailpilot.common.audit.event.AuditEvent;
import com.mailpilot.common.audit.event.AuditEventPublisher;
import com.mailpilot.common.audit.event.FieldChange;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.common.web.trace.TraceIds;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The Add / Edit contact form: which built-in and custom fields it shows, which are required, and in
 * what order. Email always comes first, shown and required. Hidden fields only leave the form; import,
 * export and filters still use them.
 */
@Service
public class ContactFormService {

    public static final String STANDARD = "STANDARD";
    public static final String CUSTOM = "CUSTOM";

    /** The built-in attributes and their labels, in their default order (email first, always). */
    public static final Map<String, String> LABELS = labels();

    /** The built-in attributes required by default (email always is). */
    static final Set<String> REQUIRED_BY_DEFAULT = Set.of("firstName");

    private final StandardFormFieldRepository standard;
    private final CustomFieldRepository custom;
    private final AuditEventPublisher audit;
    private final Clock clock;

    public ContactFormService(
            StandardFormFieldRepository standard,
            CustomFieldRepository custom,
            AuditEventPublisher audit,
            Clock clock) {
        this.standard = standard;
        this.custom = custom;
        this.audit = audit;
        this.clock = clock;
    }

    /** One field of the form. {@code id} is set for custom fields only. */
    public record FormField(
            String kind,
            String key,
            UUID id,
            String label,
            String type,
            List<String> choices,
            boolean shown,
            boolean required,
            boolean locked,
            int position) {}

    /** One field as the administrator sets it; the list order is the form order. */
    public record FormSetting(String kind, String key, boolean shown, boolean required) {}

    private static Map<String, String> labels() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("email", "Email");
        m.put("firstName", "First name");
        m.put("lastName", "Last name");
        m.put("phone", "Phone");
        m.put("company", "Company");
        m.put("jobTitle", "Job title");
        m.put("country", "Country");
        m.put("state", "State");
        m.put("city", "City");
        m.put("dateOfBirth", "Date of birth");
        return Collections.unmodifiableMap(m);
    }

    @Transactional(readOnly = true)
    public List<FormField> form() {
        List<FormField> out = new ArrayList<>();
        out.add(new FormField(STANDARD, "email", null, "Email", "EMAIL", List.of(), true, true, true, 0));
        List<FormField> rest = new ArrayList<>();
        for (StandardFormField s : standard.findAll()) {
            rest.add(new FormField(
                    STANDARD,
                    s.getKey(),
                    null,
                    LABELS.get(s.getKey()),
                    "dateOfBirth".equals(s.getKey()) ? "DATE" : "TEXT",
                    List.of(),
                    s.isShown(),
                    s.isRequired(),
                    false,
                    s.getPosition()));
        }
        for (CustomField f : custom.findAllByOrderByPositionAscLabelAsc()) {
            rest.add(new FormField(
                    CUSTOM,
                    f.getKey(),
                    f.getId(),
                    f.getLabel(),
                    f.getType().name(),
                    f.getChoices(),
                    f.isShown(),
                    f.isRequired(),
                    false,
                    f.getPosition()));
        }
        rest.sort(Comparator.comparingInt(FormField::position)
                .thenComparing(f -> CUSTOM.equals(f.kind()))
                .thenComparing(FormField::label));
        out.addAll(rest);
        return out;
    }

    /** The built-in attributes that must have a value (email not included: it always must). */
    @Transactional(readOnly = true)
    public List<String> requiredStandard() {
        return standard.findAllByOrderByPositionAsc().stream()
                .filter(StandardFormField::isRequired)
                .map(StandardFormField::getKey)
                .toList();
    }

    /**
     * Sets the form. Fields listed come first, in the order given; any field left out keeps its
     * settings and follows in its present order. Email cannot be hidden or made optional.
     */
    @Transactional
    public List<FormField> save(List<FormSetting> settings) {
        Map<String, StandardFormField> std =
                standard.findAll().stream().collect(Collectors.toMap(StandardFormField::getKey, Function.identity()));
        Map<String, CustomField> cus =
                custom.findAll().stream().collect(Collectors.toMap(CustomField::getKey, Function.identity()));
        Set<String> seen = new HashSet<>();
        List<FormSetting> ordered = new ArrayList<>();
        for (FormSetting s : settings) {
            boolean isCustom = CUSTOM.equals(s.kind());
            if ("email".equals(s.key()) && !isCustom) {
                if (!s.shown() || !s.required()) {
                    throw new BusinessRuleException("EMAIL_LOCKED", "Email is always on the form and required");
                }
                continue;
            }
            if (isCustom ? !cus.containsKey(s.key()) : !std.containsKey(s.key())) {
                throw new BusinessRuleException("UNKNOWN_FIELD", "There is no field " + s.key());
            }
            if (!seen.add(s.kind() + ":" + s.key())) {
                throw new BusinessRuleException("FIELD_TWICE", "The field " + s.key() + " is listed twice");
            }
            if (s.required() && !s.shown()) {
                throw new BusinessRuleException(
                        "HIDDEN_REQUIRED",
                        "A hidden field cannot be required: show " + s.key() + " or make it optional");
            }
            ordered.add(s);
        }
        for (FormField f : form()) {
            if (!f.locked() && !seen.contains(f.kind() + ":" + f.key())) {
                ordered.add(new FormSetting(f.kind(), f.key(), f.shown(), f.required()));
            }
        }
        apply(ordered, std, cus);
        return form();
    }

    /** Back to the defaults: built-in fields shown, first name required; custom fields after them. */
    @Transactional
    public List<FormField> reset() {
        Map<String, StandardFormField> std =
                standard.findAll().stream().collect(Collectors.toMap(StandardFormField::getKey, Function.identity()));
        List<CustomField> customs = custom.findAllByOrderByPositionAscLabelAsc();
        Map<String, CustomField> cus = new LinkedHashMap<>();
        customs.forEach(f -> cus.put(f.getKey(), f));
        List<FormSetting> ordered = new ArrayList<>();
        LABELS.keySet().stream()
                .filter(std::containsKey)
                .forEach(k -> ordered.add(new FormSetting(STANDARD, k, true, REQUIRED_BY_DEFAULT.contains(k))));
        customs.forEach(f -> ordered.add(new FormSetting(CUSTOM, f.getKey(), true, f.isRequired())));
        apply(ordered, std, cus);
        return form();
    }

    private void apply(List<FormSetting> ordered, Map<String, StandardFormField> std, Map<String, CustomField> cus) {
        Instant now = Instant.now(clock);
        UUID me = ActorContext.currentOrSystem();
        Map<String, FieldChange> changes = new LinkedHashMap<>();
        int position = 1;
        for (FormSetting s : ordered) {
            if (CUSTOM.equals(s.kind())) {
                cus.get(s.key()).showOnForm(s.shown(), s.required(), position++);
                continue;
            }
            StandardFormField f = std.get(s.key());
            String before = describe(f.isShown(), f.isRequired(), f.getPosition());
            f.set(s.shown(), s.required(), position++, now, me);
            String after = describe(f.isShown(), f.isRequired(), f.getPosition());
            if (!before.equals(after)) {
                changes.put(f.getKey(), new FieldChange(before, after));
            }
        }
        standard.flush();
        custom.flush();
        if (!changes.isEmpty()) {
            audit.publish(new AuditEvent(
                    UuidV7.generate(),
                    AuditAction.UPDATE,
                    "ContactForm",
                    "contact-form",
                    me,
                    TraceIds.current(),
                    now,
                    changes,
                    ActorContext.currentName().orElse(null)));
        }
    }

    private static String describe(boolean shown, boolean required, int position) {
        return (shown ? (required ? "required" : "optional") : "hidden") + ", place " + position;
    }
}
