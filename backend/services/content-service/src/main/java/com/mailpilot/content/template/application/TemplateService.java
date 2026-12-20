package com.mailpilot.content.template.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.error.Exceptions.PermissionDeniedException;
import com.mailpilot.common.web.query.FilterCriterion;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.content.template.application.TemplateViews.RevisionView;
import com.mailpilot.content.template.application.TemplateViews.Saved;
import com.mailpilot.content.template.application.TemplateViews.TemplateDetail;
import com.mailpilot.content.template.application.TemplateViews.TemplateSummary;
import com.mailpilot.content.template.domain.EmailTemplate;
import com.mailpilot.content.template.domain.EmailTemplate.Content;
import com.mailpilot.content.template.domain.EmailTemplateRepository;
import com.mailpilot.content.template.domain.TemplateCategory;
import com.mailpilot.content.template.domain.TemplateCategoryRepository;
import com.mailpilot.content.template.domain.TemplateEditor;
import com.mailpilot.content.template.domain.TemplateRevision;
import com.mailpilot.content.template.domain.TemplateRevisionRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Email templates (C-02 part 1): made in the drag-and-drop builder (GrapesJS with MJML, which the browser
 * turns into HTML) or as own HTML. The editor saves on its own as people work; an earlier version is kept
 * at most every {@link #AUTO_REVISION_EVERY} and at each explicit save, the newest {@link #KEEP_REVISIONS}.
 *
 * <p>C-03: a template may have one category, may be kept to its maker ("only me", the default; those whose
 * view permission reaches every record still see it) and may be starred by each person; starred ones come
 * first in the list. With OWN-scoped editing, only one's own templates change (user-level isolation).
 */
@Service
public class TemplateService {

    /** Emails bigger than this are refused; Gmail already cuts emails above about 102 KB. */
    public static final int MAX_HTML_BYTES = 1_000_000;

    public static final int MAX_PROJECT_CHARS = 5_000_000;
    public static final int KEEP_REVISIONS = 30;
    public static final Duration AUTO_REVISION_EVERY = Duration.ofMinutes(10);
    public static final String DEFAULT_NAME = "Untitled template";

    private static final Pattern SCRIPT = Pattern.compile("<\\s*script\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern JS_URL =
            Pattern.compile("(href|src)\\s*=\\s*[\"']?\\s*javascript:", Pattern.CASE_INSENSITIVE);

    private final EmailTemplateRepository templates;
    private final TemplateRevisionRepository revisions;
    private final TemplateCategoryRepository categories;
    private final ObjectMapper json;
    private final Clock clock;

    public TemplateService(
            EmailTemplateRepository templates,
            TemplateRevisionRepository revisions,
            TemplateCategoryRepository categories,
            ObjectMapper json,
            Clock clock) {
        this.templates = templates;
        this.revisions = revisions;
        this.categories = categories;
        this.json = json;
        this.clock = clock;
    }

    /** What a summary needs besides the template: category names and the asker's stars. */
    private record Labels(Map<UUID, String> categoryNames, Set<UUID> favorites) {}

    // ---- reading

    /**
     * Filters: {@code editor}, {@code category} (an id, or {@code none}) and {@code scope}: {@code all},
     * {@code mine} (made by the asker), {@code shared} (shared by others) or {@code favorites}. Starred
     * templates come first, then the asked order.
     */
    @Transactional(readOnly = true)
    public Page<TemplateSummary> list(PageQuery query) {
        Viewer viewer = Viewer.current();
        Labels labels = labels(viewer);
        Set<UUID> favorites = labels.favorites();
        Specification<EmailTemplate> ordered = (root, cq, cb) -> {
            if (cq != null && cq.getResultType() != Long.class && cq.getResultType() != long.class) {
                List<jakarta.persistence.criteria.Order> orders = new ArrayList<>();
                if (!favorites.isEmpty()) {
                    orders.add(cb.asc(cb.<Integer>selectCase()
                            .when(root.get("id").in(favorites), 0)
                            .otherwise(1)));
                }
                for (Sort.Order o : query.sort()) {
                    orders.add(
                            o.isAscending() ? cb.asc(root.get(o.getProperty())) : cb.desc(root.get(o.getProperty())));
                }
                orders.add(cb.desc(root.get("id")));
                cq.orderBy(orders);
            }
            return null;
        };
        return templates
                .findAll(spec(query, viewer, favorites).and(ordered), PageRequest.of(query.page(), query.size()))
                .map(t -> summary(t, labels));
    }

    @Transactional(readOnly = true)
    public TemplateDetail get(UUID id) {
        return detail(find(id));
    }

    // ---- filing (C-03): none of these change the version the editor saves with

    /** Puts a template in a category, or takes it out of its category ({@code categoryId} null). */
    @Transactional
    public TemplateSummary file(UUID id, UUID categoryId) {
        findToChange(id, UPDATE);
        if (categoryId != null && !categories.existsById(categoryId)) {
            throw rule("CATEGORY_NOT_FOUND", "categoryId", "This category no longer exists; reload");
        }
        templates.setCategory(id, categoryId);
        return summary(find(id));
    }

    /**
     * Shared with the team, or kept to the person who made it. Only that person decides, or someone whose view
     * and edit permissions reach every template.
     */
    @Transactional
    public TemplateSummary share(UUID id, boolean shared) {
        EmailTemplate t = find(id);
        if (!Viewer.current().mayChangeSharing(t.getCreatedBy())) {
            throw new PermissionDeniedException(
                    "TEMPLATE_NOT_YOURS", "Only the person who made this template can change who sees it");
        }
        templates.setShared(id, shared);
        return summary(find(id));
    }

    /** Stars or un-stars a template for the person asking only. */
    @Transactional
    public TemplateSummary favorite(UUID id, boolean favorite) {
        find(id);
        UUID me = Viewer.current().id();
        if (favorite) {
            templates.favorite(me, id, Instant.now(clock));
        } else {
            templates.unfavorite(me, id);
        }
        return summary(find(id));
    }

    @Transactional(readOnly = true)
    public List<RevisionView> revisions(UUID id) {
        find(id);
        return revisions.findByTemplateIdOrderByNumberDesc(id).stream()
                .map(r -> new RevisionView(
                        r.getId(), r.getNumber(), r.getHtmlBytes(), r.getSavedAt(), r.getSavedByName()))
                .toList();
    }

    /** Only the HTML that is sent, for previews and list thumbnails (without the builder project). */
    @Transactional(readOnly = true)
    public String html(UUID id) {
        return find(id).getHtml();
    }

    /** The HTML of an earlier version, to preview it before restoring. */
    @Transactional(readOnly = true)
    public String revisionHtml(UUID id, UUID revisionId) {
        return revision(id, revisionId).content().html();
    }

    // ---- changing

    /**
     * @param editor BUILDER or CODE
     * @param html own HTML for a code template (imported or pasted); for a builder template made from a
     *     starter design, the HTML of its {@code mjml}
     * @param mjml a starter design for the builder to open; ignored for code templates
     * @param categoryId the category to file it in, or null
     */
    @Transactional
    // Checkstyle ParameterNumber: every value is written together in one step; a wrapper type would only move the list
    // elsewhere.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public TemplateDetail create(
            String name, String editor, String html, String mjml, UUID categoryId, UUID campaignId) {
        TemplateEditor kind = editor(editor);
        Content content;
        if (kind == TemplateEditor.CODE) {
            content = new Content(null, null, checkedHtml(html == null ? "" : html));
        } else if (mjml != null && !mjml.isBlank()) {
            if (mjml.length() > MAX_PROJECT_CHARS) {
                throw rule("TEMPLATE_TOO_BIG", "mjml", "This template is too big to save");
            }
            // the same rule as the HTML: no scripts
            checkedHtml(mjml);
            content = new Content(null, mjml, checkedHtml(html));
        } else {
            content = new Content(null, null, "");
        }
        if (categoryId != null && !categories.existsById(categoryId)) {
            throw rule("CATEGORY_NOT_FOUND", "categoryId", "This category no longer exists; reload");
        }
        EmailTemplate created = EmailTemplate.create(
                name(name, DEFAULT_NAME), kind, content, actorName(), campaignId == null ? categoryId : null);
        created.belongTo(campaignId);
        EmailTemplate t = templates.saveAndFlush(created);
        keepRevision(t);
        return detail(t);
    }

    @Transactional
    public TemplateSummary rename(UUID id, long expectedVersion, String name) {
        EmailTemplate t = findToChange(id, UPDATE);
        checkVersion(t, expectedVersion);
        String n = name(name, null);
        if (!n.equals(t.getName())) {
            t.rename(n, actorName());
            templates.saveAndFlush(t);
        }
        return summary(t);
    }

    /**
     * Saves what the editor has now. {@code checkpoint} (the Save button) always keeps an earlier version;
     * otherwise one is kept when the last is older than {@link #AUTO_REVISION_EVERY}.
     */
    @Transactional
    // Checkstyle ParameterNumber: every value is written together in one step; a wrapper type would only move the list
    // elsewhere.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public Saved save(UUID id, long expectedVersion, String project, String mjml, String html, boolean checkpoint) {
        EmailTemplate t = findToChange(id, UPDATE);
        checkVersion(t, expectedVersion);
        Content content = t.getEditor() == TemplateEditor.BUILDER
                ? new Content(checkedProject(project), mjml, checkedHtml(html))
                : new Content(null, null, checkedHtml(html));
        boolean changed = !Objects.equals(content, t.content());
        if (changed) {
            t.replace(content, actorName());
            templates.saveAndFlush(t);
        }
        Integer kept = null;
        Optional<TemplateRevisionRepository.Summary> last = revisions.findFirstByTemplateIdOrderByNumberDesc(id);
        boolean due = last.isEmpty()
                || last.get().getSavedAt().isBefore(Instant.now(clock).minus(AUTO_REVISION_EVERY));
        if ((changed && due) || (checkpoint && (changed || last.isEmpty() || !sameAsRevision(t, last.get())))) {
            kept = keepRevision(t);
        }
        return new Saved(t.getVersion(), t.getUpdatedAt(), t.getHtmlBytes(), kept);
    }

    @Transactional
    public TemplateDetail copy(UUID id) {
        return copy(id, null, null);
    }

    /**
     * A copy. {@code campaignId}: the copy becomes that campaign's email (D-03; kept out of the template
     * list); null makes a template, also of a campaign's email ("Save as template"). {@code name}: the
     * copy's name, or "Copy of …".
     */
    @Transactional
    public TemplateDetail copy(UUID id, UUID campaignId, String newName) {
        EmailTemplate source = find(id);
        String name = newName == null || newName.isBlank() ? "Copy of " + source.getName() : name(newName, null);
        EmailTemplate copy = EmailTemplate.create(
                name.length() > 200 ? name.substring(0, 200).trim() : name,
                source.getEditor(),
                source.content(),
                actorName(),
                campaignId == null ? source.getCategoryId() : null);
        copy.belongTo(campaignId);
        EmailTemplate t = templates.saveAndFlush(copy);
        keepRevision(t);
        return detail(t);
    }

    /** Removed for good, with its earlier versions. */
    @Transactional
    public void delete(UUID id) {
        templates.delete(findToChange(id, DELETE));
    }

    /** Puts an earlier version back; what was there is kept as a version first. */
    @Transactional
    public TemplateDetail restore(UUID id, UUID revisionId, long expectedVersion) {
        EmailTemplate t = findToChange(id, UPDATE);
        checkVersion(t, expectedVersion);
        TemplateRevision r = revision(id, revisionId);
        revisions
                .findFirstByTemplateIdOrderByNumberDesc(id)
                .filter(last -> !sameAsRevision(t, last))
                .ifPresent(last -> keepRevision(t));
        t.replace(r.content(), actorName());
        templates.saveAndFlush(t);
        keepRevision(t);
        return detail(t);
    }

    // ---- helpers

    private boolean sameAsRevision(EmailTemplate t, TemplateRevisionRepository.Summary last) {
        return revisions
                .findById(last.getId())
                .map(r -> r.content().equals(t.content()))
                .orElse(false);
    }

    private int keepRevision(EmailTemplate t) {
        int number = revisions
                        .findFirstByTemplateIdOrderByNumberDesc(t.getId())
                        .map(TemplateRevisionRepository.Summary::getNumber)
                        .orElse(0)
                + 1;
        revisions.saveAndFlush(
                TemplateRevision.of(t, number, Instant.now(clock), ActorContext.currentOrSystem(), actorName()));
        revisions.trim(t.getId(), KEEP_REVISIONS);
        return number;
    }

    private TemplateRevision revision(UUID id, UUID revisionId) {
        return revisions.findByIdAndTemplateId(revisionId, id).orElseThrow(() -> NotFoundException.of("Version"));
    }

    private static final String UPDATE = "design.template.update";
    private static final String DELETE = "design.template.delete";

    /**
     * A template the asker may change with {@code permission}: one they see, and their own unless the permission
     * reaches every record. A shared template of someone else is read-only for OWN-scoped users.
     */
    private EmailTemplate findToChange(UUID id, String permission) {
        EmailTemplate t = find(id);
        if (!Viewer.current().mayChange(permission, t.getCreatedBy())) {
            throw new PermissionDeniedException(
                    "TEMPLATE_NOT_YOURS",
                    "Only the person who made this template can change it. Copy it to make your own");
        }
        return t;
    }

    /** Templates the asker may not see are "not found", so their existence is never revealed. */
    private EmailTemplate find(UUID id) {
        Viewer viewer = Viewer.current();
        return templates
                .findById(id)
                .filter(t -> viewer.sees(t.isShared(), t.getCreatedBy()))
                .orElseThrow(() -> NotFoundException.of("Template"));
    }

    private Labels labels(Viewer viewer) {
        Map<UUID, String> names = categories.findAll().stream()
                .collect(Collectors.toMap(TemplateCategory::getId, TemplateCategory::getName));
        return new Labels(names, new HashSet<>(templates.favoritesOf(viewer.id())));
    }

    private static void checkVersion(EmailTemplate t, long expected) {
        if (!Objects.equals(t.getVersion(), expected)) {
            throw new ConflictException(
                    ErrorCodes.VERSION_CONFLICT, "Someone else changed this template; reload it to see their changes");
        }
    }

    private String checkedProject(String project) {
        if (project == null || project.isBlank()) {
            return null;
        }
        if (project.length() > MAX_PROJECT_CHARS) {
            throw rule("TEMPLATE_TOO_BIG", "project", "This template is too big to save");
        }
        try {
            json.readTree(project);
        } catch (JsonProcessingException e) {
            throw rule("INVALID_PROJECT", "project", "The builder data could not be read");
        }
        return project;
    }

    /** Emails may not carry scripts, which email programs block anyway and which could run in previews. */
    static String checkedHtml(String html) {
        String h = html == null ? "" : html;
        if (h.getBytes(StandardCharsets.UTF_8).length > MAX_HTML_BYTES) {
            throw rule("TEMPLATE_TOO_BIG", "html", "Emails can be at most 1 MB of HTML");
        }
        if (SCRIPT.matcher(h).find() || JS_URL.matcher(h).find()) {
            throw rule("SCRIPT_NOT_ALLOWED", "html", "Emails cannot contain scripts; remove them and try again");
        }
        return h;
    }

    private static TemplateEditor editor(String raw) {
        try {
            return TemplateEditor.valueOf(raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw rule("INVALID_EDITOR", "editor", "Choose BUILDER or CODE");
        }
    }

    private static String name(String raw, String fallback) {
        String n = raw == null ? "" : raw.replaceAll("\\p{Cntrl}", "").trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) {
            if (fallback != null) {
                return fallback;
            }
            throw rule("NAME_REQUIRED", "name", "Give the template a name");
        }
        if (n.length() > 200) {
            throw rule("NAME_TOO_LONG", "name", "At most 200 characters");
        }
        return n;
    }

    private Specification<EmailTemplate> spec(PageQuery query, Viewer viewer, Set<UUID> favorites) {
        List<Specification<EmailTemplate>> parts = new ArrayList<>();
        // campaigns' own emails are not templates
        parts.add((root, cq, cb) -> cb.isNull(root.get("campaignId")));
        if (!viewer.all()) {
            parts.add((root, cq, cb) ->
                    cb.or(cb.isTrue(root.get("shared")), cb.equal(root.get("createdBy"), viewer.id())));
        }
        for (FilterCriterion f : query.filters()) {
            switch (f.field()) {
                case "editor" -> {
                    List<TemplateEditor> kinds = new ArrayList<>();
                    for (String v : f.values()) {
                        try {
                            kinds.add(TemplateEditor.valueOf(v.trim().toUpperCase(Locale.ROOT)));
                        } catch (IllegalArgumentException e) {
                            throw invalid(f.field());
                        }
                    }
                    parts.add((root, cq, cb) -> root.get("editor").in(kinds));
                }
                case "category" -> parts.add(category(f));
                case "scope" -> parts.add(scope(f, viewer, favorites));
                default -> throw invalid(f.field());
            }
        }
        query.search()
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .ifPresent(text -> parts.add((root, cq, cb) -> cb.like(
                        cb.lower(root.get("name")),
                        "%"
                                + text.toLowerCase(Locale.ROOT)
                                        .replace("\\", "\\\\")
                                        .replace("%", "\\%")
                                        .replace("_", "\\_")
                                + "%",
                        '\\')));
        return Specification.allOf(parts);
    }

    private static Specification<EmailTemplate> category(FilterCriterion f) {
        boolean none = false;
        List<UUID> ids = new ArrayList<>();
        for (String v : f.values()) {
            if ("none".equalsIgnoreCase(v.trim())) {
                none = true;
            } else {
                try {
                    ids.add(UUID.fromString(v.trim()));
                } catch (IllegalArgumentException e) {
                    throw invalid(f.field());
                }
            }
        }
        boolean withNone = none;
        return (root, cq, cb) -> {
            List<jakarta.persistence.criteria.Predicate> any = new ArrayList<>();
            if (withNone) {
                any.add(cb.isNull(root.get("categoryId")));
            }
            if (!ids.isEmpty()) {
                any.add(root.get("categoryId").in(ids));
            }
            return cb.or(any.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
    }

    private static Specification<EmailTemplate> scope(FilterCriterion f, Viewer viewer, Set<UUID> favorites) {
        String value = f.values().size() == 1 ? f.values().get(0).trim().toLowerCase(Locale.ROOT) : "";
        return switch (value) {
            case "all" -> (root, cq, cb) -> cb.conjunction();
            case "mine" -> (root, cq, cb) -> cb.equal(root.get("createdBy"), viewer.id());
            case "shared" ->
                (root, cq, cb) ->
                        cb.and(cb.isTrue(root.get("shared")), cb.notEqual(root.get("createdBy"), viewer.id()));
            case "favorites" ->
                (root, cq, cb) ->
                        favorites.isEmpty() ? cb.disjunction() : root.get("id").in(favorites);
            default -> throw invalid(f.field());
        };
    }

    private static BadRequestException invalid(String field) {
        return new BadRequestException(
                ErrorCodes.INVALID_QUERY,
                "invalid value for '" + field + "'",
                List.of(new ApiFieldError(field, "INVALID_VALUE", "invalid value for '" + field + "'")));
    }

    private TemplateSummary summary(EmailTemplate t) {
        Viewer viewer = Viewer.current();
        Map<UUID, String> names = t.getCategoryId() == null
                ? Map.of()
                : categories
                        .findById(t.getCategoryId())
                        .map(c -> Map.of(c.getId(), c.getName()))
                        .orElse(Map.of());
        return summary(t, new Labels(names, new HashSet<>(templates.favoritesOf(viewer.id()))));
    }

    private static TemplateSummary summary(EmailTemplate t, Labels labels) {
        return new TemplateSummary(
                t.getId(),
                t.getName(),
                t.getEditor().name(),
                t.getHtmlBytes(),
                t.getCreatedBy(),
                t.getOwnerName(),
                t.getUpdatedByName(),
                t.getCreatedAt(),
                t.getUpdatedAt(),
                t.getVersion() == null ? 0 : t.getVersion(),
                t.getCategoryId(),
                t.getCategoryId() == null ? null : labels.categoryNames().get(t.getCategoryId()),
                t.isShared(),
                labels.favorites().contains(t.getId()),
                t.getCampaignId());
    }

    private TemplateDetail detail(EmailTemplate t) {
        return new TemplateDetail(summary(t), t.getProject(), t.getMjml(), t.getHtml());
    }

    private static String actorName() {
        return ActorContext.currentName().orElse("Someone");
    }

    private static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
