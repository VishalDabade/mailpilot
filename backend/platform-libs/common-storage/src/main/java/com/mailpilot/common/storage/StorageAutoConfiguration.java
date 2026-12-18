package com.mailpilot.common.storage;

import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** A {@link LocalFileStorage} under {@code mailpilot.storage.root}. */
@AutoConfiguration
@EnableConfigurationProperties(StorageProperties.class)
public class StorageAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public FileStorage fileStorage(StorageProperties props, ObjectProvider<Clock> clock) {
        return new LocalFileStorage(
                props.rootPath(), props.maxFileSize().toBytes(), clock.getIfAvailable(Clock::systemUTC));
    }
}
