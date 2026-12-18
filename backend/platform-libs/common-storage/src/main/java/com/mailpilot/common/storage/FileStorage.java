package com.mailpilot.common.storage;

import java.io.InputStream;
import java.util.Optional;

/**
 * Where MailPilot keeps files: contact imports, exports, template images, attachments. Services
 * store only the returned {@link StoredFile#key()} in their tables, never a path, so the storage can
 * move without a data migration.
 *
 * <p>Keys look like {@code <area>/<yyyy>/<MM>/<uuid>.<ext>}. The original file name is metadata kept
 * by the caller; it never becomes part of a path.
 */
public interface FileStorage {

    /**
     * Stores {@code content} under a new key. The file is written completely before it becomes
     * visible, so a reader never sees half a file.
     *
     * @param area what the file is for, lower-case letters, digits and dashes (e.g. {@code contact-imports})
     * @param originalName the uploaded file name; only its extension is used
     * @param content read to the end, not closed
     * @throws StorageException.TooLarge if the content is bigger than {@code mailpilot.storage.max-file-size}
     */
    StoredFile store(String area, String originalName, InputStream content);

    /** Opens a stored file for reading; the caller closes the stream. Empty if the key is unknown. */
    Optional<InputStream> open(String key);

    /** Whether a file exists under the key. */
    boolean exists(String key);

    /** Removes the file. Returns false if there was none. */
    boolean delete(String key);
}
