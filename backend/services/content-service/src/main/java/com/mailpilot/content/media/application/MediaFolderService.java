package com.mailpilot.content.media.application;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.content.media.application.MediaViews.FolderDeleted;
import com.mailpilot.content.media.application.MediaViews.FolderTree;
import com.mailpilot.content.media.application.MediaViews.FolderView;
import com.mailpilot.content.media.domain.MediaFolder;
import com.mailpilot.content.media.domain.MediaFolderRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Folders of the media library (C-01 part 2): up to three levels, names unique within their parent folder
 * (case ignored). Deleting a folder never deletes an image: its images and folders move up a level. Pins
 * belong to each person and change nothing for anyone else.
 */
@Service
public class MediaFolderService {

    public static final int MAX_DEPTH = 3;
    public static final int MAX_FOLDERS = 500;
    public static final int MAX_PINNED_FOLDERS = 20;
    public static final int MAX_NAME = 100;

    private final MediaFolderRepository folders;
    private final Clock clock;

    public MediaFolderService(MediaFolderRepository folders, Clock clock) {
        this.folders = folders;
        this.clock = clock;
    }

    /** Every folder, by name, with its depth, its images (not those in folders inside it) and whether you pinned it. */
    @Transactional(readOnly = true)
    public FolderTree tree() {
        UUID owner = MediaService.owner(MediaService.VIEW);
        List<MediaFolder> all = folders.findAllByOrderByNameAsc().stream()
                .filter(f -> owner == null || owner.equals(f.getCreatedBy()))
                .toList();
        Map<UUID, MediaFolder> byId = all.stream().collect(Collectors.toMap(MediaFolder::getId, Function.identity()));
        Map<UUID, Long> counts = new HashMap<>();
        folders.imageCounts(owner).forEach(c -> counts.put(c.getFolderId(), c.getImages()));
        Set<UUID> pinned = new HashSet<>(folders.pinnedBy(currentUser()));
        List<FolderView> views = all.stream()
                .map(f -> new FolderView(
                        f.getId(),
                        f.getName(),
                        f.getParentId(),
                        depth(f, byId),
                        counts.getOrDefault(f.getId(), 0L),
                        pinned.contains(f.getId()),
                        f.getVersion() == null ? 0 : f.getVersion()))
                .toList();
        return new FolderTree(views, folders.countUnfiled(owner));
    }

    @Transactional
    public FolderView create(String rawName, UUID parentId) {
        String name = name(rawName);
        int depth = 1;
        if (parentId != null) {
            depth = depth(findToChange(parentId, MediaService.CREATE), byId()) + 1;
        }
        if (depth > MAX_DEPTH) {
            throw rule("FOLDER_TOO_DEEP", "parentId", "Folders can go at most " + MAX_DEPTH + " levels deep");
        }
        if (folders.count() >= MAX_FOLDERS) {
            throw new BusinessRuleException("FOLDER_LIMIT", "There can be at most " + MAX_FOLDERS + " folders");
        }
        requireFree(name, parentId, null);
        MediaFolder f = folders.saveAndFlush(MediaFolder.create(name, parentId));
        return new FolderView(f.getId(), f.getName(), parentId, depth, 0, false, f.getVersion());
    }

    @Transactional
    public FolderView rename(UUID id, long expectedVersion, String rawName) {
        MediaFolder f = findToChange(id, MediaService.UPDATE);
        if (!Objects.equals(f.getVersion(), expectedVersion)) {
            throw new ConflictException(
                    ErrorCodes.VERSION_CONFLICT, "Someone else changed this folder; reload and try again");
        }
        String name = name(rawName);
        if (!name.equals(f.getName())) {
            requireFree(name, f.getParentId(), f.getId());
            f.rename(name);
            folders.saveAndFlush(f);
        }
        return new FolderView(
                f.getId(),
                f.getName(),
                f.getParentId(),
                depth(f, byId()),
                0,
                folders.pinnedBy(currentUser()).contains(f.getId()),
                f.getVersion());
    }

    /**
     * Removes the folder; its images (deleted ones too, so they are restored there) and its folders move to
     * its parent folder, or to the top. A moved folder whose name is taken there gets " (2)" and so on.
     */
    @Transactional
    public FolderDeleted delete(UUID id) {
        MediaFolder f = findToChange(id, MediaService.DELETE);
        UUID parent = f.getParentId();
        // free the folder's name first: a folder inside it may have the same name
        f.rename(f.getId().toString());
        folders.saveAndFlush(f);
        Set<String> taken = folders.findChildren(parent).stream()
                .filter(s -> !s.getId().equals(f.getId()))
                .map(s -> s.getName().toLowerCase(Locale.ROOT))
                .collect(Collectors.toCollection(HashSet::new));
        List<MediaFolder> children = folders.findChildren(f.getId());
        for (MediaFolder child : children) {
            String name = freeName(child.getName(), taken);
            taken.add(name.toLowerCase(Locale.ROOT));
            child.moveTo(parent, name);
        }
        folders.saveAllAndFlush(children);
        int images = folders.moveAllImages(f.getId(), parent);
        folders.delete(f);
        folders.flush();
        return new FolderDeleted(images, children.size());
    }

    @Transactional
    public void pin(UUID id) {
        find(id);
        UUID user = currentUser();
        List<UUID> mine = folders.pinnedBy(user);
        if (!mine.contains(id) && mine.size() >= MAX_PINNED_FOLDERS) {
            throw new BusinessRuleException(
                    "PIN_LIMIT", "You can pin at most " + MAX_PINNED_FOLDERS + " folders; unpin one first");
        }
        folders.pin(user, id, Instant.now(clock));
    }

    @Transactional
    public void unpin(UUID id) {
        folders.unpin(currentUser(), List.of(id));
    }

    /**
     * The folder exists and the caller may put images in it with {@code permission}: with OWN scope only their
     * own folders (null, the top, always does).
     */
    @Transactional(readOnly = true)
    public void requireExists(UUID id, String permission) {
        if (id != null) {
            findToChange(id, permission);
        }
    }

    // ---- helpers

    private void requireFree(String name, UUID parentId, UUID except) {
        UUID me = currentUser();
        boolean taken = folders.findChildren(parentId).stream()
                .anyMatch(s -> !s.getId().equals(except)
                        && me.equals(s.getCreatedBy())
                        && s.getName().equalsIgnoreCase(name));
        if (taken) {
            throw new ConflictException("FOLDER_NAME_TAKEN", "There is already a folder named " + name + " here");
        }
    }

    static String freeName(String name, Set<String> takenLower) {
        if (!takenLower.contains(name.toLowerCase(Locale.ROOT))) {
            return name;
        }
        for (int n = 2; ; n++) {
            String suffix = " (" + n + ")";
            String base = name.length() + suffix.length() > MAX_NAME
                    ? name.substring(0, MAX_NAME - suffix.length()).trim()
                    : name;
            String candidate = base + suffix;
            if (!takenLower.contains(candidate.toLowerCase(Locale.ROOT))) {
                return candidate;
            }
        }
    }

    private Map<UUID, MediaFolder> byId() {
        return folders.findAll().stream().collect(Collectors.toMap(MediaFolder::getId, Function.identity()));
    }

    private static int depth(MediaFolder f, Map<UUID, MediaFolder> byId) {
        int depth = 1;
        UUID parent = f.getParentId();
        while (parent != null && depth <= MAX_DEPTH + 1) {
            MediaFolder p = byId.get(parent);
            if (p == null) {
                break;
            }
            depth++;
            parent = p.getParentId();
        }
        return depth;
    }

    /** A folder the caller may see; with an OWN view permission only their own, others are "not found". */
    private MediaFolder find(UUID id) {
        UUID owner = MediaService.owner(MediaService.VIEW);
        return folders.findById(id)
                .filter(f -> owner == null || owner.equals(f.getCreatedBy()))
                .orElseThrow(() -> NotFoundException.of("Folder"));
    }

    /** A folder the caller may change with {@code permission}: with OWN scope, their own only. */
    private MediaFolder findToChange(UUID id, String permission) {
        MediaFolder f = find(id);
        UUID owner = MediaService.owner(permission);
        if (owner != null && !owner.equals(f.getCreatedBy())) {
            throw NotFoundException.of("Folder");
        }
        return f;
    }

    private static String name(String raw) {
        String n = raw == null ? "" : raw.replaceAll("\\p{Cntrl}", "").trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) {
            throw rule("NAME_REQUIRED", "name", "Give the folder a name");
        }
        if (n.length() > MAX_NAME) {
            throw rule("NAME_TOO_LONG", "name", "At most " + MAX_NAME + " characters");
        }
        return n;
    }

    static UUID currentUser() {
        return ActorContext.current().orElseThrow(() -> new IllegalStateException("No signed-in user"));
    }

    private static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
