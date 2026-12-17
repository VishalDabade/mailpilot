package com.mailpilot.content.template.application;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.content.template.domain.EmailSection;
import com.mailpilot.content.template.domain.EmailSectionRepository;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reusable sections (C-02 part 2): rows saved from one email to add to others, shared across the
 * organization. Emails take a copy of the MJML, so changing or deleting a section never changes them.
 */
@Service
public class SectionService {

    public static final int MAX_MJML_BYTES = 200_000;
    public static final int MAX_SECTIONS = 200;

    private static final Pattern ONE_SECTION = Pattern.compile("^\\s*<mj-section\\b[\\s\\S]*</mj-section>\\s*$");

    private final EmailSectionRepository sections;

    public SectionService(EmailSectionRepository sections) {
        this.sections = sections;
    }

    public record SectionView(UUID id, String name, String mjml, int mjmlBytes, String ownerName, long version) {}

    @Transactional(readOnly = true)
    public List<SectionView> list() {
        return sections.findAllByOrderByNameAscIdAsc().stream()
                .map(SectionService::view)
                .toList();
    }

    @Transactional
    public SectionView create(String name, String mjml) {
        if (sections.count() >= MAX_SECTIONS) {
            throw rule("TOO_MANY_SECTIONS", "name", "There can be at most " + MAX_SECTIONS + " saved sections");
        }
        String m = mjml == null ? "" : mjml.trim();
        if (!ONE_SECTION.matcher(m).matches()) {
            throw rule("INVALID_SECTION", "mjml", "Only a whole row (mj-section) can be saved as a section");
        }
        if (m.getBytes(StandardCharsets.UTF_8).length > MAX_MJML_BYTES) {
            throw rule("SECTION_TOO_BIG", "mjml", "A section can be at most 200 KB");
        }
        // the same rule as emails: no scripts
        TemplateService.checkedHtml(m);
        String owner = ActorContext.currentName().orElse("Someone");
        return view(sections.saveAndFlush(EmailSection.create(name(name), m, owner)));
    }

    @Transactional
    public SectionView rename(UUID id, long expectedVersion, String name) {
        EmailSection s = find(id);
        if (!Objects.equals(s.getVersion(), expectedVersion)) {
            throw new ConflictException(ErrorCodes.VERSION_CONFLICT, "Someone else changed this section; reload");
        }
        s.rename(name(name));
        return view(sections.saveAndFlush(s));
    }

    /** Removed for good; emails that use it keep their copy. */
    @Transactional
    public void delete(UUID id) {
        sections.delete(find(id));
    }

    private EmailSection find(UUID id) {
        return sections.findById(id).orElseThrow(() -> NotFoundException.of("Section"));
    }

    private static SectionView view(EmailSection s) {
        return new SectionView(s.getId(), s.getName(), s.getMjml(), s.getMjmlBytes(), s.getOwnerName(), s.getVersion());
    }

    private static String name(String raw) {
        String n = raw == null ? "" : raw.replaceAll("\\p{Cntrl}", "").trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) {
            throw rule("NAME_REQUIRED", "name", "Give the section a name");
        }
        if (n.length() > 200) {
            throw rule("NAME_TOO_LONG", "name", "At most 200 characters");
        }
        return n;
    }

    private static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
