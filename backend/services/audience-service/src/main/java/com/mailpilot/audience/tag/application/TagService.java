package com.mailpilot.audience.tag.application;

import com.mailpilot.audience.contact.domain.ContactTagRepository;
import com.mailpilot.audience.tag.domain.Tag;
import com.mailpilot.audience.tag.domain.TagRepository;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Tags: free labels on contacts. */
@Service
public class TagService {

    /** The colours the screens offer (Ant Design preset names). */
    public static final Set<String> COLORS = Set.of(
            "default",
            "blue",
            "green",
            "red",
            "orange",
            "gold",
            "purple",
            "cyan",
            "magenta",
            "geekblue",
            "lime",
            "volcano");

    public record TagView(UUID id, String name, String color, long contacts, long version, Instant createdAt) {}

    private final TagRepository tags;
    private final ContactTagRepository contactTags;

    public TagService(TagRepository tags, ContactTagRepository contactTags) {
        this.tags = tags;
        this.contactTags = contactTags;
    }

    @Transactional(readOnly = true)
    public List<TagView> list() {
        Map<UUID, Long> counts = new HashMap<>();
        contactTags.countPerTag().forEach(c -> counts.put(c.getTagId(), c.getContacts()));
        return tags.findAllByOrderByNameAsc().stream()
                .map(t -> view(t, counts.getOrDefault(t.getId(), 0L)))
                .toList();
    }

    @Transactional
    public TagView create(String name, String color) {
        String clean = name.trim();
        nameFree(clean, null);
        return view(tags.save(new Tag(clean, color(color))), 0);
    }

    @Transactional
    public TagView update(UUID id, long expectedVersion, String name, String color) {
        Tag t = tags.findById(id).orElseThrow(() -> NotFoundException.of("Tag"));
        if (!Objects.equals(t.getVersion(), expectedVersion)) {
            throw new ConflictException(
                    ErrorCodes.VERSION_CONFLICT, "Someone else changed this tag; reload and try again");
        }
        String clean = name.trim();
        nameFree(clean, id);
        t.change(clean, color(color));
        tags.saveAndFlush(t);
        return list().stream().filter(v -> v.id().equals(id)).findFirst().orElseThrow();
    }

    /** Deletes the tag; it comes off every contact (the database does that). */
    @Transactional
    public void delete(UUID id) {
        tags.delete(tags.findById(id).orElseThrow(() -> NotFoundException.of("Tag")));
    }

    private void nameFree(String name, UUID self) {
        tags.findByName(name).filter(other -> !other.getId().equals(self)).ifPresent(other -> {
            throw new ConflictException("TAG_NAME_TAKEN", "There is already a tag called '" + name + "'");
        });
    }

    private static String color(String color) {
        String c = color == null || color.isBlank() ? "default" : color.trim();
        if (!COLORS.contains(c)) {
            throw new BusinessRuleException(
                    ErrorCodes.VALIDATION_FAILED,
                    "Unknown colour",
                    List.of(new ApiFieldError(
                            "color", "INVALID_COLOR", "Choose one of: " + String.join(", ", COLORS))));
        }
        return c;
    }

    private static TagView view(Tag t, long contacts) {
        return new TagView(
                t.getId(),
                t.getName(),
                t.getColor(),
                contacts,
                t.getVersion() == null ? 0 : t.getVersion(),
                t.getCreatedAt());
    }
}
