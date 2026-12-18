package com.mailpilot.delivery.provider.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.delivery.DkimVerifier;
import com.mailpilot.delivery.provider.application.MailGateway.DkimKey;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** DKIM signing (RFC 6376, relaxed/relaxed, rsa-sha256), checked by a separately written verifier. */
class DkimSignerTest {

    private static KeyPair pair;

    private static final String MESSAGE = "From: Acme News <news@acme.example>\r\n"
            + "To: ana@example.com\r\n"
            + "Subject: =?UTF-8?Q?Hello_=E2=9C=93?=\r\n"
            + "Date: Fri, 18 Dec 2026 10:00:00 +0530\r\n"
            + "Message-ID: <abc@acme.example>\r\n"
            + "MIME-Version: 1.0\r\n"
            + "Content-Type: text/plain;\r\n\tcharset=UTF-8\r\n"
            + "List-Unsubscribe: <https://acme.example/u/1>\r\n"
            + "\r\n"
            + "Hello  Ana,  \r\n"
            + "\r\n"
            + "See you.\r\n"
            + "\r\n";

    @BeforeAll
    static void key() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        pair = g.generateKeyPair();
    }

    private static String signed(String message) {
        return new String(
                DkimSigner.sign(
                        message.getBytes(StandardCharsets.ISO_8859_1),
                        new DkimKey("acme.example", "mailpilot", pair.getPrivate()),
                        Instant.parse("2026-12-18T04:30:00Z")),
                StandardCharsets.ISO_8859_1);
    }

    @Test
    void canonicalizationFollowsTheRfcExamples() {
        // RFC 6376, 3.4.6
        assertThat(DkimSigner.relaxedHeader("A", " X")).isEqualTo("a:X");
        assertThat(DkimSigner.relaxedHeader("B ", " Y\t\r\n\tZ  ")).isEqualTo("b:Y Z");
        assertThat(DkimSigner.relaxedBody(" C \r\nD \t E\r\n\r\n\r\n")).isEqualTo(" C\r\nD E\r\n");
        // an empty body hashes as the empty string
        assertThat(DkimSigner.bodyHash("")).isEqualTo("47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=");
    }

    @Test
    void aSignedEmailVerifiesAndNamesItsDomain() throws Exception {
        String out = signed(MESSAGE);

        assertThat(out)
                .startsWith("DKIM-Signature: v=1; a=rsa-sha256; c=relaxed/relaxed; d=acme.example;"
                        + " s=mailpilot; t=1797568200;");
        Map<String, String> tags = DkimVerifier.signatureTags(out);
        assertThat(tags.get("h"))
                .isEqualTo("from:to:subject:date:message-id:mime-version:content-type:list-unsubscribe");
        assertThat(DkimVerifier.verify(out, pair.getPublic())).isTrue();
        assertThat(out.split("\r\n")[0].length())
                .as("one header line, under SMTP's 998")
                .isLessThan(998);
    }

    @Test
    void anyChangeOnTheWayBreaksIt() throws Exception {
        String out = signed(MESSAGE);

        assertThat(DkimVerifier.verify(out.replace("Hello  Ana", "Hello Bob"), pair.getPublic()))
                .isFalse();
        assertThat(DkimVerifier.verify(out.replace("To: ana@example.com", "To: eve@example.com"), pair.getPublic()))
                .isFalse();
        // what relaxed canonicalization allows: other whitespace, folded headers, more empty lines at the end
        assertThat(DkimVerifier.verify(
                        out.replace("Subject: =?UTF-8", "Subject:   =?UTF-8").replace("See you.", "See   you.")
                                + "\r\n\r\n",
                        pair.getPublic()))
                .isTrue();
    }

    @Test
    void bareLineEndsAreSignedAsTheyGoOut() throws Exception {
        String out = signed(MESSAGE.replace("\r\n", "\n"));

        assertThat(out).doesNotContain("\r\r").contains("Hello  Ana,  \r\n");
        assertThat(DkimVerifier.verify(out, pair.getPublic())).isTrue();
    }
}
