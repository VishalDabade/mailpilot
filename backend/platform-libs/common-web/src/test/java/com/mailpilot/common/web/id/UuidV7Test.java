package com.mailpilot.common.web.id;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UuidV7Test {

    @Test
    void hasVersion7AndRfcVariant() {
        UUID id = UuidV7.generate();

        assertThat(id.version()).isEqualTo(7);
        assertThat(id.variant()).isEqualTo(2);
    }

    @Test
    void encodesTimestamp() {
        long millis = Instant.parse("2026-11-28T10:15:30.123Z").toEpochMilli();

        assertThat(UuidV7.timestampOf(UuidV7.at(millis)).toEpochMilli()).isEqualTo(millis);
    }

    @Test
    void sortsByCreationTime() {
        UUID earlier = UuidV7.at(1_000_000L);
        UUID later = UuidV7.at(1_000_001L);

        assertThat(earlier.toString()).isLessThan(later.toString());
    }

    @Test
    void generatedIdsAlwaysIncreaseEvenWithinOneMillisecond() {
        UUID previous = UuidV7.generate();
        for (int i = 0; i < 20_000; i++) {
            UUID next = UuidV7.generate();
            assertThat(next.toString()).as("id %d", i).isGreaterThan(previous.toString());
            previous = next;
        }
    }

    @Test
    void isUnique() {
        Set<UUID> ids = new HashSet<>();
        for (int i = 0; i < 100_000; i++) {
            ids.add(UuidV7.generate());
        }
        assertThat(ids).hasSize(100_000);
    }
}
