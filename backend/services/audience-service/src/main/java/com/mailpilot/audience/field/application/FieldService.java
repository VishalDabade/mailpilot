package com.mailpilot.audience.field.application;

import com.mailpilot.audience.contact.application.AudienceProperties;
import com.mailpilot.audience.contact.domain.ContactRepository;
import com.mailpilot.audience.field.application.FieldViews.FieldInput;
import com.mailpilot.audience.field.application.FieldViews.FieldView;
import com.mailpilot.audience.field.domain.CustomField;
import com.mailpilot.audience.field.domain.CustomFieldRepository;
import com.mailpilot.audience.field.domain.FieldType;
import com.mailpilot.audience.field.domain.StandardFormFieldRepository;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The custom fields of contacts: add, change, put in order, delete. */
@Service
public class FieldService {

    static final int MAX_CHOICES = 100;
    static final int MAX_CHOICE_LENGTH = 100;

    private final CustomFieldRepository fields;
    private final ContactRepository contacts;
    private final AudienceProperties props;
    private final StandardFormFieldRepository standard;

    public FieldService(
            CustomFieldRepository fields,
            ContactRepository contacts,
            AudienceProperties props,
            StandardFormFieldRepository standard) {
        this.fields = fields;
        this.standard = standard;
        this.contacts = contacts;
        this.props = props;
    }

    @Transactional(readOnly = true)
    public List<FieldView> list() {
        return fields.findAllByOrderByPositionAscLabelAsc().stream()
                .map(FieldService::view)
                .toList();
    }

    @Transactional
    public FieldView create(FieldInput in) {
        if (fields.count() >= props.maxCustomFields()) {
            throw new BusinessRuleException(
                    "FIELD_LIMIT_REACHED", "There can be at most " + props.maxCustomFields() + " custom fields");
        }
        FieldType type = type(in.type());
        String label = in.label().trim();
        labelFree(label, null);
        CustomField f = new CustomField(
                freeKey(label),
                label,
                type,
                choices(type, in.choices()),
                in.required(),
                Math.max(fields.lastPosition(), standard.lastPosition()) + 1);
        return view(fields.save(f));
    }

    @Transactional
    public FieldView update(UUID id, long expectedVersion, FieldInput in) {
        CustomField f = find(id);
        if (!Objects.equals(f.getVersion(), expectedVersion)) {
            throw new ConflictException(
                    ErrorCodes.VERSION_CONFLICT, "Someone else changed this field; reload and try again");
        }
        String label = in.label().trim();
        labelFree(label, id);
        f.change(label, choices(f.getType(), in.choices()), in.required());
        return view(fields.saveAndFlush(f));
    }

    /** Puts the fields in the given order; fields not listed keep their place after them. */
    @Transactional
    public List<FieldView> reorder(List<UUID> ids) {
        List<CustomField> all = new ArrayList<>(fields.findAllByOrderByPositionAscLabelAsc());
        List<CustomField> ordered = new ArrayList<>();
        for (UUID id : ids) {
            all.stream().filter(f -> f.getId().equals(id)).findFirst().ifPresent(ordered::add);
        }
        List<Integer> places =
                all.stream().map(CustomField::getPosition).sorted().toList();
        all.removeAll(ordered);
        ordered.addAll(all);
        // The custom fields swap places among themselves; the built-in ones keep theirs.
        for (int i = 0; i < ordered.size(); i++) {
            ordered.get(i).moveTo(places.get(i));
        }
        fields.flush();
        return list();
    }

    /** Deletes the field and takes its value off every contact. */
    @Transactional
    public void delete(UUID id) {
        CustomField f = find(id);
        contacts.removeCustomValue(f.getKey());
        fields.delete(f);
    }

    private CustomField find(UUID id) {
        return fields.findById(id).orElseThrow(() -> NotFoundException.of("CustomField"));
    }

    private void labelFree(String label, UUID self) {
        if (ContactFormService.LABELS.values().stream().anyMatch(l -> l.equalsIgnoreCase(label))) {
            throw new ConflictException("FIELD_LABEL_TAKEN", "'" + label + "' is a built-in contact field already");
        }
        fields.findByLabel(label).filter(other -> !other.getId().equals(self)).ifPresent(other -> {
            throw new ConflictException("FIELD_LABEL_TAKEN", "There is already a field called '" + label + "'");
        });
    }

    private static FieldType type(String value) {
        try {
            return FieldType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw invalid("type", "INVALID_TYPE", "Choose text, number, date, yes/no or choice");
        }
    }

    private static List<String> choices(FieldType type, List<String> given) {
        if (type != FieldType.CHOICE) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String c : given == null ? List.<String>of() : given) {
            String choice = c == null ? "" : c.trim();
            if (choice.isEmpty()) {
                continue;
            }
            if (choice.length() > MAX_CHOICE_LENGTH) {
                throw invalid("choices", "CHOICE_TOO_LONG", "A choice can have at most 100 characters");
            }
            if (seen.add(choice.toLowerCase(Locale.ROOT))) {
                out.add(choice);
            }
        }
        if (out.isEmpty()) {
            throw invalid("choices", "CHOICES_REQUIRED", "Give at least one choice");
        }
        if (out.size() > MAX_CHOICES) {
            throw invalid("choices", "TOO_MANY_CHOICES", "A field can have at most 100 choices");
        }
        return out;
    }

    /** "Plan type" → "plan_type"; "plan_type_2" when taken. */
    private String freeKey(String label) {
        String base = Normalizer.normalize(label, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        if (base.isEmpty() || !Character.isLetter(base.charAt(0))) {
            base = "field_" + base;
        }
        base = base.length() > 34 ? base.substring(0, 34) : base;
        String key = base;
        for (int n = 2; fields.findByKey(key).isPresent(); n++) {
            key = base + "_" + n;
        }
        return key;
    }

    private static BusinessRuleException invalid(String field, String code, String message) {
        return new BusinessRuleException(
                ErrorCodes.VALIDATION_FAILED, message, List.of(new ApiFieldError(field, code, message)));
    }

    static FieldView view(CustomField f) {
        return new FieldView(
                f.getId(),
                f.getKey(),
                f.getLabel(),
                f.getType().name(),
                f.getChoices(),
                f.isRequired(),
                f.isShown(),
                f.getPosition(),
                f.getVersion() == null ? 0 : f.getVersion(),
                f.getCreatedAt());
    }
}
