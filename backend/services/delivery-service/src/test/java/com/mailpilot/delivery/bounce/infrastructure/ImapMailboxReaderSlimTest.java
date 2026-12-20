package com.mailpilot.delivery.bounce.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.delivery.reply.application.ReplyParser;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.io.ByteArrayOutputStream;
import java.util.Properties;
import org.junit.jupiter.api.Test;

class ImapMailboxReaderSlimTest {

    @Test
    void aLargeReplyKeepsItsHeadersTextAndAttachmentNamesButNotTheFiles() throws Exception {
        MimeMessage big = new MimeMessage(Session.getInstance(new Properties()));
        big.setFrom("Ann Example <ann@example.org>");
        big.setSubject("Re: Winter sale");
        big.setHeader("In-Reply-To", "<0193@shop.example>");
        MimeMultipart alt = new MimeMultipart("alternative");
        MimeBodyPart text = new MimeBodyPart();
        text.setText("Here is the signed order.", "UTF-8");
        MimeBodyPart html = new MimeBodyPart();
        html.setText("<p>Here is the <b>signed</b> order.</p>", "UTF-8", "html");
        alt.addBodyPart(text);
        alt.addBodyPart(html);
        MimeBodyPart body = new MimeBodyPart();
        body.setContent(alt);
        MimeBodyPart file = new MimeBodyPart();
        file.setContent(new byte[3_000_000], "application/pdf");
        file.setFileName("order.pdf");
        file.setDisposition("attachment");
        file.setHeader("Content-Transfer-Encoding", "base64");
        MimeMultipart mixed = new MimeMultipart("mixed");
        mixed.addBodyPart(body);
        mixed.addBodyPart(file);
        big.setContent(mixed);
        big.saveChanges();
        big.setHeader("Message-ID", "<big-1@example.org>");
        // read back as from the server, so parts report their encoded sizes
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        big.writeTo(raw);
        MimeMessage received = new MimeMessage(
                Session.getInstance(new Properties()), new java.io.ByteArrayInputStream(raw.toByteArray()));

        byte[] slim = ImapMailboxReader.slim(received);

        assertThat(slim.length).isLessThan(10_000);
        ReplyParser.Parsed p = ReplyParser.parse(slim, 7).orElseThrow();
        assertThat(p.headerId()).isEqualTo("<big-1@example.org>");
        assertThat(p.answers()).isEmpty(); // not one of ours: the id is no UUID
        assertThat(p.fromEmail()).isEqualTo("ann@example.org");
        assertThat(p.subject()).isEqualTo("Re: Winter sale");
        assertThat(p.text()).contains("signed order");
        assertThat(p.html()).contains("<b>signed</b>");
        assertThat(p.attachments()).hasSize(1);
        assertThat(p.attachments().get(0).name()).isEqualTo("order.pdf");
        // about the file's size, not the stub's
        assertThat(p.attachments().get(0).size()).isBetween(2_900_000L, 3_100_000L);
    }
}
