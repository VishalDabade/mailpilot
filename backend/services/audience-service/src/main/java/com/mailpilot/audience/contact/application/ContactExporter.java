package com.mailpilot.audience.contact.application;

import com.mailpilot.audience.contact.application.ContactViews.CustomFilter;
import com.mailpilot.audience.contact.domain.Contact;
import com.mailpilot.audience.contact.domain.ContactRepository;
import com.mailpilot.audience.field.domain.CustomField;
import com.mailpilot.audience.field.domain.CustomFieldRepository;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.query.FilterCriterion;
import com.mailpilot.common.web.query.PageQuery;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.math.BigDecimal;
import java.sql.Array;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads contacts for an export, page by page in a fixed order, as rows of text: the same contacts the
 * contact list shows for the same filters (or the chosen contacts), limited to the exporter's own
 * contacts when that is all they may see.
 */
@Service
public class ContactExporter {

    /** The most contacts that may be chosen one by one. */
    public static final int MAX_CHOSEN = 1000;

    /**
     * Which contacts.
     *
     * @param contactIds chosen contacts; when given, the filters are not used
     * @param owner the only creator whose contacts may be exported, or null for all
     */
    public record Criteria(
            List<FilterCriterion> filters, String q, List<CustomFilter> custom, List<UUID> contactIds, UUID owner) {

        public Criteria {
            filters = filters == null ? List.of() : List.copyOf(filters);
            custom = custom == null ? List.of() : List.copyOf(custom);
            contactIds = contactIds == null ? List.of() : List.copyOf(contactIds);
        }
    }

    /** One page of rows; {@code last} is where the next page starts, null at the end. */
    public record Chunk(List<List<String>> rows, UUID last) {}

    private static final Map<String, String> STANDARD = standard();

    private final ContactRepository contacts;
    private final CustomFieldRepository fields;
    private final JdbcTemplate jdbc;
    private final EntityManager em;

    public ContactExporter(
            ContactRepository contacts, CustomFieldRepository fields, JdbcTemplate jdbc, EntityManager em) {
        this.contacts = contacts;
        this.fields = fields;
        this.jdbc = jdbc;
        this.em = em;
    }

    private static Map<String, String> standard() {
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
        m.put("status", "Status");
        m.put("source", "Source");
        m.put("consentAt", "Consent given");
        m.put("tags", "Tags");
        m.put("lists", "Lists");
        m.put("groups", "Groups");
        m.put("owner", "Added by");
        m.put("createdAt", "Added");
        m.put("updatedAt", "Changed");
        return m;
    }

    /** Every column that can be exported, key to name, in the order the picker lists them. */
    @Transactional(readOnly = true)
    public Map<String, String> columns() {
        Map<String, String> labels = new LinkedHashMap<>(STANDARD);
        fields.findAll().stream()
                .sorted((a, b) -> Integer.compare(a.getPosition(), b.getPosition()))
                .forEach(f -> labels.put(ContactImporter.CUSTOM + f.getKey(), f.getLabel()));
        return labels;
    }

    /** The column names of the file, in the order asked; refuses unknown or repeated columns. */
    @Transactional(readOnly = true)
    public List<String> headers(List<String> columns) {
        if (columns == null || columns.isEmpty()) {
            throw rule("NO_COLUMNS", "Choose at least one column");
        }
        if (columns.size() != new java.util.HashSet<>(columns).size()) {
            throw rule("COLUMN_TWICE", "Each column can be chosen once");
        }
        Map<String, String> labels = columns();
        List<String> out = new ArrayList<>();
        for (String c : columns) {
            String label = labels.get(c);
            if (label == null) {
                throw rule("UNKNOWN_COLUMN", "There is no column " + c);
            }
            out.add(label);
        }
        return out;
    }

    @Transactional(readOnly = true)
    public long count(Criteria criteria) {
        return contacts.count(spec(criteria, null));
    }

    /** The ids of up to {@code size} matching contacts after {@code after}, in id order (bulk actions). */
    @Transactional(readOnly = true)
    public List<UUID> ids(Criteria criteria, UUID after, int size) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<UUID> cq = cb.createQuery(UUID.class);
        Root<Contact> root = cq.from(Contact.class);
        Predicate where = spec(criteria, after).toPredicate(root, cq, cb);
        cq.select(root.<UUID>get("id")).orderBy(cb.asc(root.get("id")));
        if (where != null) {
            cq.where(where);
        }
        return em.createQuery(cq).setMaxResults(size).getResultList();
    }

    /** Up to {@code size} contacts after {@code after} (by id, which grows with time), as text. */
    @Transactional(readOnly = true)
    public Chunk page(Criteria criteria, List<String> columns, UUID after, int size) {
        List<Contact> page = contacts.findBy(
                spec(criteria, after), q -> q.sortBy(Sort.by("id")).limit(size).all());
        if (page.isEmpty()) {
            return new Chunk(List.of(), null);
        }
        List<UUID> ids = page.stream().map(Contact::getId).toList();
        Map<UUID, String> tags = columns.contains("tags")
                ? names(
                        "select ct.contact_id, t.name from contact_tag ct join tag t on t.id = ct.tag_id"
                                + " where ct.contact_id = any(?) order by lower(t.name)",
                        ids)
                : Map.of();
        Map<UUID, String> lists = columns.contains("lists")
                ? names(
                        "select m.contact_id, l.name from list_member m join contact_list l on l.id = m.list_id"
                                + " where m.contact_id = any(?) and l.deleted_at is null order by lower(l.name)",
                        ids)
                : Map.of();
        Map<UUID, String> groups = columns.contains("groups")
                ? names(
                        "select m.contact_id, g.name from group_member m join contact_group g on g.id = m.group_id"
                                + " where m.contact_id = any(?) and g.deleted_at is null order by lower(g.name)",
                        ids)
                : Map.of();
        List<List<String>> rows = new ArrayList<>(page.size());
        for (Contact c : page) {
            List<String> row = new ArrayList<>(columns.size());
            for (String column : columns) {
                row.add(value(c, column, tags, lists, groups));
            }
            rows.add(row);
        }
        return new Chunk(rows, page.size() < size ? null : page.getLast().getId());
    }

    private static String value(
            Contact c, String column, Map<UUID, String> tags, Map<UUID, String> lists, Map<UUID, String> groups) {
        if (column.startsWith(ContactImporter.CUSTOM)) {
            return custom(c.getCustom().get(column.substring(ContactImporter.CUSTOM.length())));
        }
        return switch (column) {
            case "email" -> c.getEmail();
            case "firstName" -> c.getFirstName();
            case "lastName" -> c.getLastName();
            case "phone" -> c.getPhone();
            case "company" -> c.getCompany();
            case "jobTitle" -> c.getJobTitle();
            case "country" -> c.getCountry();
            case "state" -> c.getState();
            case "city" -> c.getCity();
            case "dateOfBirth" -> text(c.getDateOfBirth());
            case "status" -> c.getStatus().name();
            case "source" -> c.getSource().name();
            case "consentAt" -> text(c.getConsentAt());
            case "tags" -> tags.get(c.getId());
            case "lists" -> lists.get(c.getId());
            case "groups" -> groups.get(c.getId());
            case "owner" -> c.getOwnerName();
            case "createdAt" -> text(c.getCreatedAt());
            case "updatedAt" -> text(c.getUpdatedAt());
            default -> null;
        };
    }

    private static String custom(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof Double || v instanceof Float || v instanceof BigDecimal) {
            return new BigDecimal(v.toString()).stripTrailingZeros().toPlainString();
        }
        return v.toString();
    }

    private static String text(LocalDate d) {
        return d == null ? null : d.toString();
    }

    private static String text(Instant i) {
        return i == null ? null : i.toString();
    }

    /** contact id → "a, b, c" */
    private Map<UUID, String> names(String sql, List<UUID> ids) {
        Map<UUID, List<String>> found = new HashMap<>();
        jdbc.query(
                sql,
                ps -> {
                    Array array = ps.getConnection().createArrayOf("uuid", ids.toArray());
                    ps.setArray(1, array);
                },
                rs -> {
                    found.computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>())
                            .add(rs.getString(2));
                });
        Map<UUID, String> out = new HashMap<>();
        found.forEach((id, names) -> out.put(id, String.join(", ", names)));
        return out;
    }

    private Specification<Contact> spec(Criteria c, UUID after) {
        Specification<Contact> base;
        if (!c.contactIds().isEmpty()) {
            List<UUID> ids = c.contactIds();
            base = (root, cq, cb) -> root.get("id").in(ids);
            if (c.owner() != null) {
                UUID owner = c.owner();
                base = base.and((root, cq, cb) -> cb.equal(root.get("createdBy"), owner));
            }
        } else {
            Map<String, CustomField> byKey = new HashMap<>();
            fields.findAll().forEach(f -> byKey.put(f.getKey(), f));
            base = ContactSpecifications.of(
                    new PageQuery(0, 1, List.of(), c.filters(), c.q()),
                    c.custom(),
                    byKey,
                    Optional.ofNullable(c.owner()));
        }
        if (after == null) {
            return base;
        }
        return base.and((root, cq, cb) -> cb.greaterThan(root.<UUID>get("id"), after));
    }

    private static BusinessRuleException rule(String code, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError("columns", code, message)));
    }
}
