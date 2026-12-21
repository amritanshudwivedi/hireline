package com.hireline.adapter.email;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import jakarta.mail.internet.MimeMessage;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import com.hireline.app.email.MailRouting;
import com.hireline.core.email.OutgoingEmail;

/** Every email goes as plain text plus the HTML built from it. */
class SmtpMultipartTest {

    @Test
    void anEmailCarriesThePlainTextAndItsHtml() throws Exception {
        List<MimeMessage> sent = new ArrayList<>();
        var mail = new JavaMailSenderImpl() {
            @Override
            public void send(MimeMessage message) {
                sent.add(message);
            }
        };
        var props = new MailProperties();
        props.setHost("localhost");
        var sender = new SmtpEmailSender(mail, new MailRouting("hiring@example.com", "", false), props);

        sender.send(new OutgoingEmail("priya@example.com", "Thanks for applying: SDR",
                "Hi Priya,\n\nPick your time here:\nhttp://localhost:8080/book/t\n", "<p>Pick a time</p>"));

        var raw = new ByteArrayOutputStream();
        sent.getFirst().writeTo(raw);
        String mime = raw.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(mime).contains("multipart/alternative").contains("text/plain").contains("text/html")
                .contains("Pick a time");
        assertThat(sent.getFirst().getSubject()).isEqualTo("Thanks for applying: SDR");
    }

    @Test
    void aSenderAddressThatDoesNotParseHoldsTheEmailForARetryInsteadOfFailingIt() {
        // Found in review: before HTML, such an address surfaced from send() and the emails waited.
        var props = new MailProperties();
        props.setHost("localhost");
        var sender = new SmtpEmailSender(new JavaMailSenderImpl(), new MailRouting("HireLine <jobs@x>>", "", false),
                props);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> sender.send(new OutgoingEmail("p@example.com", "s", "b", null)))
                .isInstanceOf(com.hireline.core.email.EmailServerUnavailableException.class);
    }

    @Test
    void aRedirectAddressThatDoesNotParseHoldsTheEmailForARetry() {
        // Found in review: with a redirect, the address is our setting, not the candidate's.
        var props = new MailProperties();
        props.setHost("localhost");
        var sender = new SmtpEmailSender(new JavaMailSenderImpl(), new MailRouting("hiring@example.com", "me@x.com", false),
                props);

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        sender.send(new OutgoingEmail("me@x.com,team+c21@x.com", "s", "b", null)))
                .isInstanceOf(com.hireline.core.email.EmailServerUnavailableException.class);
    }
}
