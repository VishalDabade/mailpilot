package com.mailpilot.platform.settings.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class LogoTypeTest {

    private static byte[] bytes(int... values) {
        byte[] b = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            b[i] = (byte) values[i];
        }
        return b;
    }

    @Test
    void imagesAreRecognisedByTheirOwnBytes() {
        assertThat(CompanySettingsService.imageType(bytes(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)))
                .isEqualTo("image/png");
        assertThat(CompanySettingsService.imageType(bytes(0xFF, 0xD8, 0xFF, 0xE0)))
                .isEqualTo("image/jpeg");
        assertThat(CompanySettingsService.imageType(bytes('R', 'I', 'F', 'F', 1, 2, 3, 4, 'W', 'E', 'B', 'P')))
                .isEqualTo("image/webp");
    }

    @Test
    void everythingElseIsRefused() {
        assertThat(CompanySettingsService.imageType("<svg/>".getBytes(StandardCharsets.UTF_8)))
                .isNull();
        assertThat(CompanySettingsService.imageType("GIF89a".getBytes(StandardCharsets.UTF_8)))
                .isNull();
        assertThat(CompanySettingsService.imageType(new byte[0])).isNull();
        assertThat(CompanySettingsService.imageType(bytes('R', 'I', 'F', 'F', 1, 2, 3, 4, 'W', 'A', 'V', 'E')))
                .isNull();
    }
}
