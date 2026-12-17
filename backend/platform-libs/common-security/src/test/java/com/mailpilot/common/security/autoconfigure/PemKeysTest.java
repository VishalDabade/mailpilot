package com.mailpilot.common.security.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;

class PemKeysTest {

    @Test
    void readsPemPublicKey() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        RSAPublicKey key = (RSAPublicKey) gen.generateKeyPair().getPublic();
        String pem = "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(key.getEncoded())
                + "\n-----END PUBLIC KEY-----\n";

        RSAPublicKey read = PemKeys.readRsaPublicKey(new ByteArrayResource(pem.getBytes()) {
            @Override
            public boolean exists() {
                return true;
            }
        });

        assertThat(read.getModulus()).isEqualTo(key.getModulus());
    }

    @Test
    void missingFileExplainsHowToCreateIt() {
        assertThatThrownBy(() -> PemKeys.readRsaPublicKey(new FileSystemResource("does/not/exist.pem")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DevToken.java --init");
    }

    @Test
    void rejectsGarbage() {
        assertThatThrownBy(() -> PemKeys.parse("-----BEGIN PUBLIC KEY-----\nbm9wZQ==\n-----END PUBLIC KEY-----"))
                .isInstanceOf(IllegalStateException.class);
    }
}
