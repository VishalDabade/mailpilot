package com.mailpilot.common.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * {@link FileStorage} on the local disk. Files are first written to {@code <root>/.tmp} and then
 * moved into place, so a crash never leaves a partial file under a real key.
 */
public class LocalFileStorage implements FileStorage {

    static final Pattern AREA = Pattern.compile("^[a-z][a-z0-9-]{0,39}$");
    static final Pattern KEY =
            Pattern.compile("^[a-z][a-z0-9-]{0,39}/\\d{4}/\\d{2}/[0-9a-f-]{36}(\\.[a-z0-9]{1,10})?$");
    private static final Pattern EXTENSION = Pattern.compile("^[a-z0-9]{1,10}$");
    private static final int BUFFER = 64 * 1024;

    private final Path root;
    private final long maxBytes;
    private final Clock clock;

    public LocalFileStorage(Path root, long maxBytes, Clock clock) {
        this.root = root.toAbsolutePath().normalize();
        this.maxBytes = maxBytes;
        this.clock = clock;
        try {
            Files.createDirectories(this.root.resolve(".tmp"));
        } catch (IOException e) {
            throw new StorageException("Cannot create storage folder " + this.root, e);
        }
    }

    @Override
    public StoredFile store(String area, String originalName, InputStream content) {
        if (area == null || !AREA.matcher(area).matches()) {
            throw new IllegalArgumentException("Storage area must match " + AREA.pattern());
        }
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(ZoneOffset.UTC));
        String key = "%s/%04d/%02d/%s%s"
                .formatted(area, now.getYear(), now.getMonthValue(), UUID.randomUUID(), extensionOf(originalName));
        Path target = resolve(key);
        Path temp = null;
        try {
            temp = Files.createTempFile(root.resolve(".tmp"), "upload-", ".part");
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            long size = copyLimited(content, temp, sha);
            Files.createDirectories(target.getParent());
            move(temp, target);
            return new StoredFile(key, size, HexFormat.of().formatHex(sha.digest()));
        } catch (IOException e) {
            throw new StorageException("Cannot store file in area " + area, e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } finally {
            deleteQuietly(temp);
        }
    }

    @Override
    public Optional<InputStream> open(String key) {
        try {
            return Optional.of(Files.newInputStream(resolve(key)));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new StorageException("Cannot read stored file", e);
        }
    }

    @Override
    public boolean exists(String key) {
        return Files.isRegularFile(resolve(key));
    }

    @Override
    public boolean delete(String key) {
        try {
            return Files.deleteIfExists(resolve(key));
        } catch (IOException e) {
            throw new StorageException("Cannot delete stored file", e);
        }
    }

    /** Only keys this class made are accepted, so a key can never point outside the root. */
    Path resolve(String key) {
        if (key == null || !KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Not a storage key");
        }
        Path path = root.resolve(key).normalize();
        if (!path.startsWith(root)) {
            throw new IllegalArgumentException("Not a storage key");
        }
        return path;
    }

    static String extensionOf(String name) {
        if (name == null) {
            return "";
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return EXTENSION.matcher(ext).matches() ? "." + ext : "";
    }

    private long copyLimited(InputStream in, Path temp, MessageDigest sha) throws IOException {
        byte[] buf = new byte[BUFFER];
        long total = 0;
        try (OutputStream out = Files.newOutputStream(temp)) {
            int n;
            while ((n = in.read(buf)) >= 0) {
                total += n;
                if (total > maxBytes) {
                    throw new StorageException.TooLarge(maxBytes);
                }
                sha.update(buf, 0, n);
                out.write(buf, 0, n);
            }
        }
        return total;
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to);
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // a leftover .part file in .tmp is harmless
        }
    }
}
