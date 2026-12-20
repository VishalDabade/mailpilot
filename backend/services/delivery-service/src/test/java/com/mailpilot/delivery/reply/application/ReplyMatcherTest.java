package com.mailpilot.delivery.reply.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ReplyMatcherTest {

    @Test
    void prefixesAndTagsAreLeftOutOfTheSubject() {
        assertThat(ReplyMatcher.bare("Re: Winter sale")).isEqualTo("winter sale");
        assertThat(ReplyMatcher.bare("RE: Fwd: AW:  Winter   sale ")).isEqualTo("winter sale");
        assertThat(ReplyMatcher.bare("[EXTERNAL] Re[2]: Winter sale")).isEqualTo("winter sale");
        assertThat(ReplyMatcher.bare("Winter sale: re-stocked")).isEqualTo("winter sale: re-stocked");
        assertThat(ReplyMatcher.bare(null)).isEmpty();
    }

    @Test
    void aReplyAnswersTheEmailWhoseSubjectItRepeats() {
        assertThat(ReplyMatcher.answers("Re: Winter sale", "Winter sale")).isTrue();
        assertThat(ReplyMatcher.answers("SV: winter SALE", "Winter sale")).isTrue();
        assertThat(ReplyMatcher.answers("Re: Spring news", "Winter sale")).isFalse();
        assertThat(ReplyMatcher.answers("Re: Winter sale extra", "Winter sale")).isFalse();
        assertThat(ReplyMatcher.answers("", "Winter sale")).isFalse();
        // merge tags match whatever was put in their place; other characters are taken literally
        assertThat(ReplyMatcher.answers("Re: Winter sale for Cara", "Winter sale for {{first_name}}"))
                .isTrue();
        assertThat(ReplyMatcher.answers("Re: Hi Cara, 20% off", "Hi {{contact.first_name}}, 20% off"))
                .isTrue();
        assertThat(ReplyMatcher.answers("Re: 1+1 offer", "1+1 offer")).isTrue();
        assertThat(ReplyMatcher.answers("Re: 11 offer", "1+1 offer")).isFalse();
    }

    @Test
    void answersGetTheirSubjectAndQuote() {
        assertThat(ReplyAnswers.subject(null, "Re: Winter sale")).isEqualTo("Re: Winter sale");
        assertThat(ReplyAnswers.subject("", "Winter sale")).isEqualTo("Re: Winter sale");
        assertThat(ReplyAnswers.subject("  Our prices ", "Winter sale")).isEqualTo("Our prices");
    }
}
