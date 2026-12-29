package com.mailpilot.content.media.application;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.audit.event.AuditAction;
import com.mailpilot.common.audit.event.AuditEvent;
import com.mailpilot.common.audit.event.AuditEventPublisher;
import com.mailpilot.common.audit.event.FieldChange;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.storage.FileStorage;
import com.mailpilot.common.storage.StoredFile;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.common.web.id.UuidV7;
import com.mailpilot.common.web.query.FilterCriterion;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.trace.TraceIds;
import com.mailpilot.content.media.application.ImageFiles.Inspected;
import com.mailpilot.content.media.application.ImageFiles.Kind;
import com.mailpilot.content.media.application.ImageFiles.NotAnImage;
import com.mailpilot.content.media.application.ImageFiles.Written;
import com.mailpilot.content.media.application.MediaViews.BulkResult;
import com.mailpilot.content.media.application.MediaViews.DeletedMedia;
import com.mailpilot.content.media.application.MediaViews.MediaView;
import com.mailpilot.content.media.application.MediaViews.PublicFile;
import com.mailpilot.content.media.application.MediaViews.Rejected;
import com.mailpilot.content.media.application.MediaViews.UploadResult;
import com.mailpilot.content.media.application.MediaViews.Usage;
import com.mailpilot.content.media.domain.MediaAsset;
import com.mailpilot.content.media.domain.MediaAssetRepository;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The media library (C-01): upload images, list and search them, rename them and set their alt text, make
 * smaller copies, delete and restore them. Files sit in local storage; links to them are public and signed
 * ({@link MediaLinks}) so email programs can load them. A deleted image still loads for
 * {@code deleted-kept-for}, then the image and its files are removed for good.
 */
@Service
public class MediaService {

    /** The biggest image file and the most files at once. */
    public static final long MAX_FILE_BYTES = 10L * 1024 * 1024;

    public static final int MAX_FILES = 20;
    /** The narrowest copy that can be made. */
    public static final int MIN_WIDTH = 16;
    /** The most images one request may move, pin or delete, and the most pins one person keeps. */
    public static final int MAX_BULK = 100;

    public static final int MAX_PINNED = 100;

    static final String AREA = "media";
    static final String THUMB_AREA = "media-thumbs";

    private static final Logger log = LoggerFactory.getLogger(MediaService.class);

    /** One uploaded file, read only when its turn comes. */
    public record Upload(String fileName, long size, Opener opener) {}

    @FunctionalInterface
    public interface Opener {
        InputStream open() throws IOException;
    }

    private final MediaAssetRepository assets;
    private final MediaFolderService folders;
    private final FileStorage storage;
    private final MediaLinks links;
    private final MediaProperties props;
    private final AuditEventPublisher audit;
    private final TransactionTemplate tx;
    private final Clock clock;

    // Checkstyle ParameterNumber: Spring constructor injection, one parameter per collaborator.
    @SuppressWarnings("checkstyle:ParameterNumber")
    public MediaService(
            MediaAssetRepository assets,
            MediaFolderService folders,
            FileStorage storage,
            MediaLinks links,
            MediaProperties props,
            AuditEventPublisher audit,
            Clock clock,
            PlatformTransactionManager transactions) {
        this.tx = new TransactionTemplate(transactions);
        this.assets = assets;
        this.folders = folders;
        this.storage = storage;
        this.links = links;
        this.props = props;
        this.audit = audit;
        this.clock = clock;
    }

    // ---- reading

    @Transactional(readOnly = true)
    public Page<MediaView> list(PageQuery query) {
        Set<UUID> pinned = pinned();
        Specification<MediaAsset> spec = spec(query, pinned);
        UUID owner = owner(VIEW);
        if (owner != null) {
            spec = spec.and((root, cq, cb) -> cb.equal(root.get("createdBy"), owner));
        }
        return assets.findAll(spec, query.toPageable()).map(m -> view(m, pinned));
    }

    @Transactional(readOnly = true)
    public MediaView get(UUID id) {
        return view(find(id), pinned());
    }

    @Transactional(readOnly = true)
    public Usage usage() {
        MediaAssetRepository.Usage u = assets.usage(owner(VIEW));
        return new Usage(u.getImages(), u.getBytes());
    }

    @Transactional(readOnly = true)
    public Page<DeletedMedia> deleted(int page, int size) {
        return assets.findAllDeleted(owner(VIEW), PageRequest.of(page, size))
                .map(m -> new DeletedMedia(
                        m.getId(),
                        m.getName(),
                        thumbUrl(m),
                        m.getDeletedAt(),
                        m.getDeletedAt().plus(props.deletedKeptFor())));
    }

    /**
     * The file behind a public link, or empty when the link is wrong or the image is gone. Deleted images
     * still load until they are removed for good, so emails already sent keep their pictures.
     */
    @Transactional(readOnly = true)
    public Optional<PublicFile> open(UUID id, String variant, String signature) {
        if (!links.valid(id, variant, signature)) {
            return Optional.empty();
        }
        return assets.findAnyById(id).flatMap(m -> {
            if (MediaLinks.THUMBNAIL.equals(variant) && m.getThumbKey() != null) {
                String type = m.getThumbKey().endsWith(".png") ? "image/png" : "image/jpeg";
                return storage.open(m.getThumbKey()).map(in -> new PublicFile(type, "\"t-" + m.getSha256() + "\"", in));
            }
            if (MediaLinks.ORIGINAL.equals(variant) || MediaLinks.THUMBNAIL.equals(variant)) {
                return storage.open(m.getFileKey())
                        .map(in -> new PublicFile(m.getContentType(), "\"" + m.getSha256() + "\"", in));
            }
            return Optional.empty();
        });
    }

    // ---- uploading

    /** Takes each file that is a fitting image and reports the others; one bad file does not stop the rest. */
    public UploadResult upload(List<Upload> files, UUID folderId) {
        folders.requireExists(folderId, CREATE);
        if (files == null || files.isEmpty()) {
            throw rule("NO_FILES", "files", "Choose at least one image");
        }
        if (files.size() > MAX_FILES) {
            throw rule("TOO_MANY_FILES", "files", "Upload at most " + MAX_FILES + " images at a time");
        }
        List<MediaView> uploaded = new ArrayList<>();
        List<Rejected> rejected = new ArrayList<>();
        for (Upload f : files) {
            String fileName = cleanName(f.fileName());
            if (f.size() > MAX_FILE_BYTES) {
                rejected.add(new Rejected(fileName, "FILE_TOO_LARGE", "Images can be at most 10 MB"));
                continue;
            }
            if (f.size() == 0) {
                rejected.add(new Rejected(fileName, "EMPTY_FILE", "The file is empty"));
                continue;
            }
            try (InputStream in = f.opener().open()) {
                byte[] bytes = in.readNBytes((int) MAX_FILE_BYTES + 1);
                if (bytes.length > MAX_FILE_BYTES) {
                    rejected.add(new Rejected(fileName, "FILE_TOO_LARGE", "Images can be at most 10 MB"));
                    continue;
                }
                Inspected img = ImageFiles.inspect(bytes);
                uploaded.add(view(save(fileName, null, bytes, img, null, folderId), Set.of()));
            } catch (NotAnImage e) {
                rejected.add(new Rejected(fileName, e.code(), e.getMessage()));
            } catch (IOException e) {
                log.warn("Could not read an uploaded image", e);
                rejected.add(new Rejected(fileName, "UPLOAD_FAILED", "The file could not be read; try again"));
            }
        }
        return new UploadResult(uploaded, rejected);
    }

    /** Stores the file and its thumbnail, then the record; the files are removed again if that fails. */
    // Checkstyle ParameterNumber: every value is written together in one step; a wrapper type would only move the list
    // elsewhere.
    @SuppressWarnings("checkstyle:ParameterNumber")
    private MediaAsset save(String name, String altText, byte[] bytes, Inspected img, UUID resizedFrom, UUID folderId)
            throws IOException {
        StoredFile file = storage.store(AREA, "image." + img.kind().extension(), new ByteArrayInputStream(bytes));
        StoredFile thumb = null;
        try {
            if (img.kind().decodable()) {
                Written t = ImageFiles.thumbnail(img);
                thumb = storage.store(THUMB_AREA, "thumb." + t.kind().extension(), new ByteArrayInputStream(t.bytes()));
            }
            MediaAsset m = MediaAsset.create(
                    name,
                    altText,
                    new MediaAsset.Stored(
                            img.kind().contentType(),
                            file.key(),
                            thumb == null ? null : thumb.key(),
                            file.sizeBytes(),
                            img.width(),
                            img.height(),
                            img.animated(),
                            file.sha256()),
                    resizedFrom,
                    folderId,
                    actorName());
            return assets.saveAndFlush(m);
        } catch (IOException | RuntimeException e) {
            storage.delete(file.key());
            if (thumb != null) {
                storage.delete(thumb.key());
            }
            throw e;
        }
    }

    // ---- changing

    @Transactional
    public MediaView update(UUID id, long expectedVersion, String name, String altText) {
        MediaAsset m = findToChange(id, UPDATE);
        if (!Objects.equals(m.getVersion(), expectedVersion)) {
            throw new ConflictException(
                    ErrorCodes.VERSION_CONFLICT, "Someone else changed this image; reload and try again");
        }
        String n = name(name);
        String alt = altText == null || altText.isBlank() ? null : altText.trim();
        if (alt != null && alt.length() > 500) {
            throw rule("ALT_TEXT_TOO_LONG", "altText", "At most 500 characters");
        }
        if (!m.update(n, alt).isEmpty()) {
            assets.saveAndFlush(m);
        }
        return view(m, pinned());
    }

    /** A copy {@code width} pixels wide, in proportion; the image itself stays as it is. */
    public MediaView resize(UUID id, int width) {
        MediaAsset m = findToChange(id, CREATE);
        Kind kind = Kind.ofContentType(m.getContentType());
        if (!kind.decodable()) {
            throw new BusinessRuleException("NOT_RESIZABLE", "WebP images cannot be resized here");
        }
        if (m.isAnimated()) {
            throw new BusinessRuleException(
                    "NOT_RESIZABLE", "Animated GIFs cannot be resized here; the copy would lose the animation");
        }
        if (width < MIN_WIDTH || width >= m.getWidth()) {
            throw rule(
                    "INVALID_WIDTH",
                    "width",
                    "Choose a width from " + MIN_WIDTH + " to " + (m.getWidth() - 1) + " pixels");
        }
        try (InputStream in = storage.open(m.getFileKey())
                .orElseThrow(() -> new BusinessRuleException("FILE_MISSING", "The image file is missing"))) {
            Inspected original = ImageFiles.inspect(in.readAllBytes());
            Written copy = ImageFiles.resize(original, width);
            String name = trimName(
                    baseName(m.getName()) + "-" + width + "px." + copy.kind().extension());
            return view(
                    save(
                            name,
                            m.getAltText(),
                            copy.bytes(),
                            ImageFiles.inspect(copy.bytes()),
                            m.getId(),
                            m.getFolderId()),
                    Set.of());
        } catch (NotAnImage e) {
            throw new BusinessRuleException(e.code(), e.getMessage());
        } catch (IOException e) {
            throw new BusinessRuleException("RESIZE_FAILED", "The copy could not be made; try again");
        }
    }

    /** Hidden from the library at once; its links keep working until it is removed for good. */
    @Transactional
    public void delete(UUID id) {
        MediaAsset m = findToChange(id, DELETE);
        m.markDeleted(Instant.now(clock));
        assets.saveAndFlush(m);
    }

    /** Deletes each chosen image that is still in the library. */
    @Transactional
    public BulkResult deleteAll(List<UUID> ids) {
        List<MediaAsset> found = mine(assets.findAllById(bulk(ids)), DELETE);
        Instant now = Instant.now(clock);
        found.forEach(m -> m.markDeleted(now));
        assets.saveAllAndFlush(found);
        return new BulkResult(found.size());
    }

    /** Puts the chosen images in a folder, or in none for null. Their links do not change. */
    @Transactional
    public BulkResult move(List<UUID> ids, UUID folderId) {
        List<UUID> chosen = bulk(ids);
        folders.requireExists(folderId, UPDATE);
        List<MediaAsset> moved = mine(assets.findAllById(chosen), UPDATE).stream()
                .filter(m -> m.moveTo(folderId))
                .toList();
        assets.saveAllAndFlush(moved);
        return new BulkResult(moved.size());
    }

    /** Pins or unpins images for the person asking only. */
    @Transactional
    public BulkResult pin(List<UUID> ids, boolean pin) {
        List<UUID> chosen = bulk(ids);
        UUID user = MediaFolderService.currentUser();
        if (!pin) {
            return new BulkResult(assets.unpin(user, chosen));
        }
        if (owner(VIEW) != null) {
            chosen = mine(assets.findAllById(chosen), VIEW).stream()
                    .map(MediaAsset::getId)
                    .toList();
        }
        Set<UUID> mine = new HashSet<>(assets.pinnedBy(user));
        long adding = chosen.stream().filter(id -> !mine.contains(id)).count();
        if (mine.size() + adding > MAX_PINNED) {
            throw new BusinessRuleException(
                    "PIN_LIMIT", "You can pin at most " + MAX_PINNED + " images; unpin some first");
        }
        return new BulkResult(assets.pin(user, chosen, Instant.now(clock)));
    }

    /** Back in the library, in the folder it was in (or the one that folder's contents moved to). */
    @Transactional
    public MediaView restore(UUID id) {
        UUID owner = owner(DELETE);
        MediaAsset m = assets.findDeleted(id)
                .filter(a -> owner == null || owner.equals(a.getCreatedBy()))
                .orElseThrow(() -> NotFoundException.of("Image"));
        m.restore();
        assets.saveAndFlush(m);
        return view(m, pinned());
    }

    /**
     * Removes images deleted long enough ago: the rows and their audit entries in one short transaction,
     * then the files from the file store, without holding a database connection (a file that cannot be
     * deleted is only left over, never pointed to).
     *
     * @return images removed
     */
    public int purgeDeleted() {
        List<MediaAsset> old = assets.findDeletedBefore(Instant.now(clock).minus(props.deletedKeptFor()));
        if (old.isEmpty()) {
            return 0;
        }
        Integer removed = tx.execute(status -> {
            int n = assets.purge(old.stream().map(MediaAsset::getId).toList());
            for (MediaAsset m : old) {
                audit.publish(new AuditEvent(
                        UuidV7.generate(),
                        AuditAction.DELETE,
                        "MediaAsset",
                        m.getId().toString(),
                        ActorContext.SYSTEM,
                        TraceIds.current(),
                        Instant.now(clock),
                        Map.of("name", new FieldChange(m.getName(), null)),
                        "MailPilot"));
            }
            return n;
        });
        for (MediaAsset m : old) {
            storage.delete(m.getFileKey());
            if (m.getThumbKey() != null) {
                storage.delete(m.getThumbKey());
            }
        }
        return removed == null ? 0 : removed;
    }

    // ---- helpers

    private Set<UUID> pinned() {
        return new HashSet<>(assets.pinnedBy(MediaFolderService.currentUser()));
    }

    private static List<UUID> bulk(List<UUID> ids) {
        List<UUID> chosen = ids == null
                ? List.of()
                : ids.stream().filter(Objects::nonNull).distinct().toList();
        if (chosen.isEmpty()) {
            throw rule("NO_IMAGES", "ids", "Choose at least one image");
        }
        if (chosen.size() > MAX_BULK) {
            throw rule("TOO_MANY_IMAGES", "ids", "Choose at most " + MAX_BULK + " images at a time");
        }
        return chosen;
    }

    private MediaView view(MediaAsset m, Set<UUID> pinned) {
        Kind kind = Kind.ofContentType(m.getContentType());
        return new MediaView(
                m.getId(),
                m.getName(),
                m.getAltText(),
                m.getContentType(),
                m.getSizeBytes(),
                m.getWidth(),
                m.getHeight(),
                m.isAnimated(),
                kind.decodable() && !m.isAnimated() && m.getWidth() > MIN_WIDTH,
                links.url(m.getId(), MediaLinks.ORIGINAL, MediaLinks.fileName(m.getName(), kind.extension())),
                thumbUrl(m),
                m.getResizedFrom(),
                m.getFolderId(),
                pinned.contains(m.getId()),
                m.getCreatedBy(),
                m.getOwnerName(),
                m.getCreatedAt(),
                m.getUpdatedAt(),
                m.getVersion() == null ? 0 : m.getVersion());
    }

    private String thumbUrl(MediaAsset m) {
        String ext = m.getThumbKey() == null
                ? Kind.ofContentType(m.getContentType()).extension()
                : m.getThumbKey().substring(m.getThumbKey().lastIndexOf('.') + 1);
        return links.url(m.getId(), MediaLinks.THUMBNAIL, MediaLinks.fileName(m.getName(), ext));
    }

    static final String VIEW = "design.media.view";
    static final String CREATE = "design.media.create";
    static final String UPDATE = "design.media.update";
    static final String DELETE = "design.media.delete";

    /** The uploader the caller is limited to with {@code permission} (OWN scope), or null for all. */
    static UUID owner(String permission) {
        return MailPilotSecurity.ownerLimit(permission).orElse(null);
    }

    /** An image the caller may see; with an OWN view permission only their own, others are "not found". */
    private MediaAsset find(UUID id) {
        UUID owner = owner(VIEW);
        return assets.findById(id)
                .filter(m -> owner == null || owner.equals(m.getCreatedBy()))
                .orElseThrow(() -> NotFoundException.of("Image"));
    }

    /** An image the caller may change with {@code permission}: with OWN scope, their own only. */
    private MediaAsset findToChange(UUID id, String permission) {
        MediaAsset m = find(id);
        UUID owner = owner(permission);
        if (owner != null && !owner.equals(m.getCreatedBy())) {
            throw NotFoundException.of("Image");
        }
        return m;
    }

    /** Of {@code found}, those the caller may change with {@code permission}. */
    private static List<MediaAsset> mine(List<MediaAsset> found, String permission) {
        UUID owner = owner(permission);
        UUID viewer = owner(VIEW);
        return found.stream()
                .filter(m -> (owner == null || owner.equals(m.getCreatedBy()))
                        && (viewer == null || viewer.equals(m.getCreatedBy())))
                .toList();
    }

    private Specification<MediaAsset> spec(PageQuery query, Set<UUID> pinned) {
        List<Specification<MediaAsset>> parts = new ArrayList<>();
        for (FilterCriterion f : query.filters()) {
            if ("folder".equals(f.field())) {
                parts.add(folderSpec(f));
                continue;
            }
            if ("pinned".equals(f.field())) {
                parts.add(pinnedSpec(f, pinned));
                continue;
            }
            List<String> types = new ArrayList<>();
            for (String v : f.values()) {
                String t = v.trim().toUpperCase(Locale.ROOT);
                try {
                    types.add(Kind.valueOf("JPG".equals(t) ? "JPEG" : t).contentType());
                } catch (IllegalArgumentException e) {
                    throw new BadRequestException(
                            ErrorCodes.INVALID_QUERY,
                            "invalid value for '" + f.field() + "'",
                            List.of(new ApiFieldError(
                                    f.field(), "INVALID_VALUE", "invalid value for '" + f.field() + "'")));
                }
            }
            parts.add((root, cq, cb) -> root.get("contentType").in(types));
        }
        query.search().map(String::trim).filter(s -> !s.isEmpty()).ifPresent(text -> {
            String like = "%" + escape(text.toLowerCase(Locale.ROOT)) + "%";
            parts.add((root, cq, cb) -> cb.or(
                    cb.like(cb.lower(root.get("name")), like, '\\'),
                    cb.like(cb.lower(root.get("altText")), like, '\\')));
        });
        return Specification.allOf(parts);
    }

    /** {@code folder:eq:<id>} or {@code folder:eq:none}: the images directly in that folder, or in none. */
    private static Specification<MediaAsset> folderSpec(FilterCriterion f) {
        String v = f.values().isEmpty() ? "" : f.values().get(0).trim();
        if ("none".equalsIgnoreCase(v)) {
            return (root, cq, cb) -> cb.isNull(root.get("folderId"));
        }
        try {
            UUID id = UUID.fromString(v);
            return (root, cq, cb) -> cb.equal(root.get("folderId"), id);
        } catch (IllegalArgumentException e) {
            throw invalid(f);
        }
    }

    /** {@code pinned:eq:true|false}, for the person asking. */
    private static Specification<MediaAsset> pinnedSpec(FilterCriterion f, Set<UUID> pinned) {
        String v = f.values().isEmpty() ? "" : f.values().get(0).trim().toLowerCase(Locale.ROOT);
        if ("true".equals(v)) {
            return pinned.isEmpty()
                    ? (root, cq, cb) -> cb.disjunction()
                    : (root, cq, cb) -> root.get("id").in(pinned);
        }
        if ("false".equals(v)) {
            return pinned.isEmpty()
                    ? (root, cq, cb) -> cb.conjunction()
                    : (root, cq, cb) -> cb.not(root.get("id").in(pinned));
        }
        throw invalid(f);
    }

    private static BadRequestException invalid(FilterCriterion f) {
        return new BadRequestException(
                ErrorCodes.INVALID_QUERY,
                "invalid value for '" + f.field() + "'",
                List.of(new ApiFieldError(f.field(), "INVALID_VALUE", "invalid value for '" + f.field() + "'")));
    }

    /** The uploaded file's name without any folder, control characters or extra spaces. */
    static String cleanName(String raw) {
        String n = raw == null ? "" : raw;
        n = n.substring(Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\')) + 1);
        n = n.replaceAll("\\p{Cntrl}", "").trim().replaceAll("\\s+", " ");
        return n.isEmpty() ? "image" : trimName(n);
    }

    private static String trimName(String n) {
        return n.length() > 200 ? n.substring(0, 200).trim() : n;
    }

    private static String baseName(String name) {
        return name.replaceAll("\\.[A-Za-z0-9]{1,5}$", "");
    }

    private static String name(String raw) {
        String n = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) {
            throw rule("NAME_REQUIRED", "name", "Give the image a name");
        }
        if (n.length() > 200) {
            throw rule("NAME_TOO_LONG", "name", "At most 200 characters");
        }
        return n;
    }

    private static String actorName() {
        return ActorContext.currentName().orElse("Someone");
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static BusinessRuleException rule(String code, String field, String message) {
        return new BusinessRuleException(code, message, List.of(new ApiFieldError(field, code, message)));
    }
}
