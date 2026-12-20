package com.mailpilot.common.storage;

import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** A {@link LocalFileStorage} under {@code mailpilot.storage.root}, or an {@link S3FileStorage} when {@code mailpilot.storage.type=s3}. */
@AutoConfiguration
@EnableConfigurationProperties(StorageProperties.class)
public class StorageAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public FileStorage fileStorage(StorageProperties props, ObjectProvider<Clock> clock) {
        if (props.usesS3()) {
            StorageProperties.S3 s3 = props.s3();
            return new S3FileStorage(
                    s3.endpoint(),
                    s3.region(),
                    s3.bucket(),
                    s3.accessKey(),
                    s3.secretKey(),
                    s3.prefix(),
                    props.maxFileSize().toBytes(),
                    clock.getIfAvailable(Clock::systemUTC));
        }
        if (!"local".equalsIgnoreCase(props.type())) {
            throw new IllegalArgumentException("mailpilot.storage.type must be local or s3");
        }
        return new LocalFileStorage(
                props.rootPath(), props.maxFileSize().toBytes(), clock.getIfAvailable(Clock::systemUTC));
    }
}
