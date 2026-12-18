package com.mailpilot.delivery.bounce.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.delivery.bounce.domain.BounceKind;
import org.junit.jupiter.api.Test;

class BounceClassifierTest {

    @Test
    void enhancedCodesDecide() {
        assertThat(BounceClassifier.classify("5.1.1", "550 5.1.1 The email account does not exist"))
                .isEqualTo(BounceKind.HARD);
        assertThat(BounceClassifier.classify("5.2.2", "552 5.2.2 Mailbox full")).isEqualTo(BounceKind.SOFT);
        assertThat(BounceClassifier.classify("5.2.1", null)).isEqualTo(BounceKind.HARD);
        assertThat(BounceClassifier.classify("4.4.7", "Message expired")).isEqualTo(BounceKind.SOFT);
        assertThat(BounceClassifier.classify(
                        "5.7.1", "550 5.7.1 Our system has detected that this message is likely unsolicited mail"))
                .isEqualTo(BounceKind.BLOCKED);
        assertThat(BounceClassifier.classify("5.4.4", "Unable to route")).isEqualTo(BounceKind.HARD);
        assertThat(BounceClassifier.classify("2.0.0", null)).isNull();
    }

    @Test
    void withoutEnhancedCodesTheWordsDecide() {
        assertThat(BounceClassifier.classify(null, "550 No such user here")).isEqualTo(BounceKind.HARD);
        assertThat(BounceClassifier.classify(null, "550 Message rejected as spam"))
                .isEqualTo(BounceKind.BLOCKED);
        assertThat(BounceClassifier.classify(null, "554 Transaction failed")).isEqualTo(BounceKind.BLOCKED);
        assertThat(BounceClassifier.classify(null, "552 Mailbox is full")).isEqualTo(BounceKind.SOFT);
        assertThat(BounceClassifier.classify(null, "421 Try again later")).isEqualTo(BounceKind.SOFT);
        assertThat(BounceClassifier.classify(null, "something went wrong")).isEqualTo(BounceKind.SOFT);
    }

    @Test
    void findsTheCode() {
        assertThat(BounceClassifier.code("smtp; 550 5.1.1 <a@b.c>: user unknown"))
                .isEqualTo("5.1.1");
        assertThat(BounceClassifier.code("550 No such user")).isEqualTo("550");
        assertThat(BounceClassifier.code("IP 10.1.2.3 refused")).isNull();
    }
}
