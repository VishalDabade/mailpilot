package com.mailpilot.common.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class StoragePropertiesTest {

    /** A service run from its own folder points at the shared folder with "../"; that must bind. */
    @Test
    void aRelativeRootOutsideTheWorkingFolderBinds() {
        Binder binder = new Binder(
                new MapConfigurationPropertySource(Map.of("mailpilot.storage.root", "../../../storage/platform")));

        StorageProperties props = binder.bindOrCreate("mailpilot.storage", StorageProperties.class);

        assertThat(props.rootPath()).isEqualTo(Path.of("../../../storage/platform"));
        assertThat(props.maxFileSize().toMegabytes()).isEqualTo(25);
    }
}
