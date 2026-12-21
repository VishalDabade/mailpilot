package com.mailpilot.delivery.reply.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.delivery.reply.application.ReplyViews.Design;
import com.mailpilot.delivery.reply.application.ReplyViews.ReplyAll;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DesignHtmlTest {

    @Test
    void keepsTheDesignOfATemplate() {
        Design d = DesignHtml.fromDocument("<!doctype html><html><head><title>T</title>"
                + "<!--[if mso]><style>.mso{width:1px}</style><![endif]-->"
                + "<!--[if !mso]><!--><style>@media (min-width:480px){.col > p{width:50%}}</style><!--<![endif]-->"
                + "</head><body style=\"background:#eee\" onload=\"x()\">"
                + "<!--[if mso | IE]><table width=\"600\"><tr><td><![endif]-->"
                + "<table width=\"600\" cellpadding=\"0\"><tr><td align=\"center\" style=\"padding:8px\">"
                + "<img src=\"https://cdn.example/a.png\" alt=\"a > b\" width=\"100\">"
                + "<a href=\"https://shop.example/?a=1&amp;b=2\">Buy</a></td></tr></table>"
                + "<!--[if mso | IE]></td></tr></table><![endif]--><!-- note --></body></html>");
        assertThat(d.css()).isEqualTo("@media (min-width:480px){.col > p{width:50%}}");
        assertThat(d.html())
                .isEqualTo("<div style=\"background:#eee\">"
                        + "<!--[if mso | IE]><table width=\"600\"><tr><td><![endif]-->"
                        + "<table width=\"600\" cellpadding=\"0\"><tr><td align=\"center\" style=\"padding:8px\">"
                        + "<img src=\"https://cdn.example/a.png\" alt=\"a &gt; b\" width=\"100\">"
                        + "<a href=\"https://shop.example/?a=1&amp;b=2\" target=\"_blank\" rel=\"noopener noreferrer\">"
                        + "Buy</a></td></tr></table>"
                        + "<!--[if mso | IE]></td></tr></table><![endif]--></div>");
        // cleaning what the editor sends back changes nothing more
        assertThat(DesignHtml.clean(d)).isEqualTo(d);
        assertThat(DesignHtml.clean(new Design("", " "))).isNull();
    }

    @Test
    void dropsAnythingThatCouldRunOrSendData() {
        assertThat(DesignHtml.html("<p onclick=\"x()\">Hi<script>alert(1)</script></p>"))
                .isEqualTo("<p>Hi</p>");
        assertThat(DesignHtml.html("<img src=\"javascript:x\" onerror=\"x()\"><a href=\" javascript:x\">a</a>"))
                .isEqualTo("<img><a>a</a>");
        assertThat(DesignHtml.html("<a href=\"&#106;avascript:x\">a</a>")).isEqualTo("<a>a</a>");
        assertThat(DesignHtml.html("<form action=\"https://x\"><input name=\"p\">ok</form><iframe src=\"x\"></iframe>"))
                .isEqualTo("ok");
        assertThat(DesignHtml.html("<!--[if mso]><script>x</script><![endif]-->ok"))
                .isEqualTo("ok");
        assertThat(DesignHtml.html("<b style=\"width:expression(x)\">a</b>")).isEqualTo("<b>a</b>");
        assertThat(DesignHtml.html("<img alt=\"\"><b title='x\" onload=\"y'>a</b>"))
                .isEqualTo("<img alt=\"\"><b title=\"x&quot; onload=&quot;y\">a</b>");
        assertThat(DesignHtml.css("a{color:red}</style><script>x</script>")).doesNotContain("<");
    }

    @Test
    void replyAllGoesToEveryoneElseOnce() {
        ReplyAll all = ReplyService.replyAll(
                "ann@example.org",
                List.of("News@shop.example", "bob@example.org", "ANN@example.org"),
                List.of("cy@example.org", "bob@example.org", "sales@shop.example"),
                Set.of("news@shop.example", "sales@shop.example"));
        assertThat(all.to()).containsExactly("ann@example.org", "bob@example.org");
        assertThat(all.cc()).containsExactly("cy@example.org");
    }
}
