package com.mailpilot.common.storage;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * {@code mailpilot.storage.*}
 *
 * @param root folder all files live under; every service uses its own sub-folder of the shared root. Text,
 *     not a Path: Spring's Path conversion treats the value as a resource and refuses a relative
 *     {@code ../storage}, which a service run from its own folder needs.
 * @param maxFileSize largest file accepted by {@link FileStorage#store}
 */
@ConfigurationProperties("mailpilot.storage")
public record StorageProperties(@DefaultValue("./storage") String root, @DefaultValue("25MB") DataSize maxFileSize) {

    /** The root folder, relative ones taken from the working folder. */
    public Path rootPath() {
        return Path.of(root);
    }
}
