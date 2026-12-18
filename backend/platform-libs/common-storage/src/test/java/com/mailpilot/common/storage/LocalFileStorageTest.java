package com.mailpilot.common.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalFileStorageTest {

    @TempDir
    Path root;

    private LocalFileStorage storage;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-14T10:00:00Z"), ZoneOffset.UTC);
        storage = new LocalFileStorage(root, 16, clock);
    }

    private static InputStream text(String s) {
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void storesUnderAreaAndMonthAndReadsBack() throws Exception {
        StoredFile file = storage.store("contact-imports", "Leads Q4.CSV", text("email\na@x.io\n"));

        assertThat(file.key()).matches("contact-imports/2026/12/[0-9a-f-]{36}\\.csv");
        assertThat(file.sizeBytes()).isEqualTo(13);
        assertThat(file.sha256()).hasSize(64);
        assertThat(storage.exists(file.key())).isTrue();
        try (InputStream in = storage.open(file.key()).orElseThrow()) {
            assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("email\na@x.io\n");
        }
    }

    @Test
    void sameContentHasSameHash() {
        assertThat(storage.store("images", "a.png", text("abc")).sha256())
                .isEqualTo(storage.store("images", "b.png", text("abc")).sha256());
    }

    @Test
    void tooLargeFileIsRefusedAndLeavesNothingBehind() throws Exception {
        assertThatThrownBy(() -> storage.store("images", "big.png", text("x".repeat(17))))
                .isInstanceOf(StorageException.TooLarge.class);

        try (var files = Files.walk(root)) {
            assertThat(files.filter(Files::isRegularFile)).isEmpty();
        }
    }

    @Test
    void fileNamesNeverBecomePaths() {
        StoredFile file = storage.store("images", "../../etc/passwd", text("x"));

        assertThat(file.key())
                .startsWith("images/2026/12/")
                .doesNotContain("..")
                .doesNotContain("passwd");
        assertThat(LocalFileStorage.extensionOf("evil.p/hp")).isEmpty();
        assertThat(LocalFileStorage.extensionOf("noext")).isEmpty();
        assertThat(LocalFileStorage.extensionOf("photo.JPEG")).isEqualTo(".jpeg");
    }

    @Test
    void foreignKeysAndBadAreasAreRejected() {
        assertThatThrownBy(() -> storage.open("../secret.txt")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.open("images/2026/12/../../x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.store("Images", "a.png", text("x")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.store("../x", "a.png", text("x")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unknownKeyIsEmptyAndDeleteReportsWhetherSomethingWasRemoved() {
        StoredFile file = storage.store("exports", "contacts.csv", text("x"));

        assertThat(storage.delete(file.key())).isTrue();
        assertThat(storage.delete(file.key())).isFalse();
        assertThat(storage.open(file.key())).isEmpty();
        assertThat(storage.exists(file.key())).isFalse();
    }
}
