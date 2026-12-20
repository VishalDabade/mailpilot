package com.mailpilot.delivery.reply.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AnswerHtmlTest {

    @Test
    void keepsSimpleFormatting() {
        assertThat(AnswerHtml.clean("<div><b>Hi</b> <i>there</i><br><u>u</u> <s>s</s></div>"))
                .isEqualTo("<div><b>Hi</b> <i>there</i><br><u>u</u> <s>s</s></div>");
        assertThat(AnswerHtml.clean("<ul><li>one</li><li>two</li></ul>"))
                .isEqualTo("<ul><li>one</li><li>two</li></ul>");
        assertThat(AnswerHtml.clean("<span style=\"color: rgb(192, 0, 0); font-weight: bold\">red</span>"))
                .isEqualTo("<span style=\"color:rgb(192, 0, 0);font-weight:bold;\">red</span>");
        assertThat(AnswerHtml.clean("<a href=\"https://shop.example/a?b=1&amp;c=2\">link</a>"))
                .isEqualTo(
                        "<a href=\"https://shop.example/a?b=1&amp;c=2\" target=\"_blank\" rel=\"noopener noreferrer\">"
                                + "link</a>");
        // the editor's <font> becomes a styled span
        assertThat(AnswerHtml.clean("<font size=\"5\" color=\"#0070c0\" face=\"Georgia\">big</font>"))
                .isEqualTo("<span style=\"font-size:24px;color:#0070c0;font-family:Georgia;\">big</span>");
    }

    @Test
    void dropsAnythingThatCouldRunOrLoad() {
        assertThat(AnswerHtml.clean("<p onclick=\"x()\" class=\"a\">Hi<script>alert(1)</script></p>"))
                .isEqualTo("<p>Hi</p>");
        assertThat(AnswerHtml.clean("<a href=\"javascript:alert(1)\">x</a>")).isEqualTo("<a>x</a>");
        assertThat(AnswerHtml.clean("<img src=x onerror=alert(1)>text")).isEqualTo("text");
        assertThat(AnswerHtml.clean("<style>body{}</style><iframe src=\"https://x\"></iframe>ok"))
                .isEqualTo("ok");
        assertThat(AnswerHtml.clean("<span style=\"background:url(https://x/t.gif);color:red\">a</span>"))
                .isEqualTo("<span style=\"color:red;\">a</span>");
        assertThat(AnswerHtml.clean("<span style=\"width:expression(alert(1))\">a</span>"))
                .isEqualTo("<span>a</span>");
        assertThat(AnswerHtml.clean("<!-- hidden --><b>a")).isEqualTo("<b>a</b>");
        assertThat(AnswerHtml.clean("1 < 2 and 3 > 2")).isEqualTo("1 &lt; 2 and 3 &gt; 2");
        assertThat(AnswerHtml.clean("<b><i>x</b></i>")).isEqualTo("<b><i>x</i></b>");
    }
}
