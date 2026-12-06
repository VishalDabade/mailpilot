package com.mailpilot.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class UuidBytesTest {

    @Test
    void roundTripsAndKeepsTimeOrder() {
        UUID id = UuidV7.next();
        byte[] bytes = UuidBytes.toBytes(id);
        assertThat(bytes).hasSize(16);
        assertThat(UuidBytes.fromBytes(bytes)).isEqualTo(id);
        assertThat(bytes[6] & 0xF0).isEqualTo(0x70);
        assertThat(UuidBytes.toBytes(null)).isNull();
        assertThat(UuidBytes.fromBytes(null)).isNull();
        assertThatThrownBy(() -> UuidBytes.fromBytes(new byte[3])).isInstanceOf(IllegalArgumentException.class);
    }
}
