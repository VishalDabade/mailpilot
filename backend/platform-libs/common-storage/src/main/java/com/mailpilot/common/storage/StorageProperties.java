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
 * @param type {@code local} (files under {@code root}) or {@code s3} (an S3-compatible store such as MinIO)
 * @param s3 the object store, when {@code type} is {@code s3}
 */
@ConfigurationProperties("mailpilot.storage")
public record StorageProperties(
        @DefaultValue("./storage") String root,
        @DefaultValue("25MB") DataSize maxFileSize,
        @DefaultValue("local") String type,
        @DefaultValue S3 s3) {

    /**
     * {@code mailpilot.storage.s3.*}
     *
     * @param endpoint the store's API address, for example {@code http://localhost:9000} (MinIO's API port, not its console)
     * @param region signing region; MinIO accepts the default
     * @param bucket created on first upload if missing
     * @param accessKey the user or access key
     * @param secretKey its password or secret key
     * @param prefix this service's folder in the bucket, for example {@code content}
     */
    public record S3(
            String endpoint,
            @DefaultValue("us-east-1") String region,
            @DefaultValue("mailpilot") String bucket,
            String accessKey,
            String secretKey,
            @DefaultValue("") String prefix) {}

    /** Whether files go to the object store rather than the local disk. */
    public boolean usesS3() {
        return "s3".equalsIgnoreCase(type);
    }

    /** The root folder, relative ones taken from the working folder. */
    public Path rootPath() {
        return Path.of(root);
    }
}
