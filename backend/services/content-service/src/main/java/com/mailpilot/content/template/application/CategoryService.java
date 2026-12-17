package com.mailpilot.content.template.application;

import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.content.template.application.TemplateViews.CategoryView;
import com.mailpilot.content.template.domain.TemplateCategory;
import com.mailpilot.content.template.domain.TemplateCategoryRepository;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Template categories (C-03): one flat list shared by everyone, at most {@link #MAX_CATEGORIES}. Deleting one
 * keeps its templates, without a category.
 */
@Service
public class CategoryService {

    public static final int MAX_CATEGORIES = 50;
    public static final int MAX_NAME = 60;

    private static final UUID NONE = new UUID(0L, 0L);

    private final TemplateCategoryRepository categories;

    public CategoryService(TemplateCategoryRepository categories) {
        this.categories = categories;
    }

    @Transactional(readOnly = true)
    public List<CategoryView> list() {
        Viewer viewer = Viewer.current();
        Map<UUID, Long> counts = categories.countTemplates(viewer.id(), viewer.all()).stream()
                .collect(Collectors.toMap(
                        TemplateCategoryRepository.Count::getCategoryId,
                        TemplateCategoryRepository.Count::getTemplates));
        return categories.findAllByOrderByNameAsc().stream()
                .map(c -> view(c, counts.getOrDefault(c.getId(), 0L)))
                .toList();
    }

    @Transactional
    public CategoryView create(String rawName) {
        String name = name(rawName);
        if (categories.count() >= MAX_CATEGORIES) {
            throw rule("TOO_MANY_CATEGORIES", "There can be at most " + MAX_CATEGORIES + " categories");
        }
        requireFree(name, NONE);
        return view(categories.saveAndFlush(TemplateCategory.create(name)), 0);
    }

    @Transactional
    public CategoryView rename(UUID id, long expectedVersion, String rawName) {
        TemplateCategory c = find(id);
        if (!Objects.equals(c.getVersion(), expectedVersion)) {
            throw new ConflictException(ErrorCodes.VERSION_CONFLICT, "Someone else changed this category; reload");
        }
        String name = name(rawName);
        if (!name.equals(c.getName())) {
            requireFree(name, id);
            c.rename(name);
            categories.saveAndFlush(c);
        }
        Viewer viewer = Viewer.current();
        long count = categories.countTemplates(viewer.id(), viewer.all()).stream()
                .filter(n -> id.equals(n.getCategoryId()))
                .mapToLong(TemplateCategoryRepository.Count::getTemplates)
                .sum();
        return view(c, count);
    }

    /** Removed for good; its templates stay, without a category. */
    @Transactional
    public void delete(UUID id) {
        categories.delete(find(id));
    }

    private TemplateCategory find(UUID id) {
        return categories.findById(id).orElseThrow(() -> NotFoundException.of("Category"));
    }

    private void requireFree(String name, UUID except) {
        if (categories.nameTaken(name, except)) {
            throw new BusinessRuleException(
                    "CATEGORY_NAME_TAKEN",
                    "There is already a category with this name",
                    List.of(new ApiFieldError(
                            "name", "CATEGORY_NAME_TAKEN", "There is already a category with this name")));
        }
    }

    private static String name(String raw) {
        String n = raw == null ? "" : raw.replaceAll("\\p{Cntrl}", "").trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) {
            throw new BusinessRuleException(
                    "NAME_REQUIRED",
                    "Give the category a name",
                    List.of(new ApiFieldError("name", "NAME_REQUIRED", "Give the category a name")));
        }
        if (n.length() > MAX_NAME) {
            throw new BusinessRuleException(
                    "NAME_TOO_LONG",
                    "At most " + MAX_NAME + " characters",
                    List.of(new ApiFieldError("name", "NAME_TOO_LONG", "At most " + MAX_NAME + " characters")));
        }
        return n;
    }

    private static CategoryView view(TemplateCategory c, long templates) {
        return new CategoryView(c.getId(), c.getName(), templates, c.getVersion() == null ? 0 : c.getVersion());
    }

    private static BusinessRuleException rule(String code, String message) {
        return new BusinessRuleException(code, message);
    }
}
