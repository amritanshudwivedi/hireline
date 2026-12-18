package com.hireline.adapter.email;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.hireline.app.email.MailRouting;

class SmtpEmailSenderTest {

    @Test
    void realMailServerNeedsRedirectOrExplicitPermission() {
        assertThatThrownBy(() -> SmtpEmailSender.checkSafe("smtp.gmail.com", new MailRouting("f", "", false)))
                .hasMessageContaining("MAIL_REDIRECT_TO");
        assertThatCode(() -> SmtpEmailSender.checkSafe("smtp.gmail.com", new MailRouting("f", "me@example.com", false)))
                .doesNotThrowAnyException();
        assertThatCode(() -> SmtpEmailSender.checkSafe("smtp.gmail.com", new MailRouting("f", "", true)))
                .doesNotThrowAnyException();
    }

    @Test
    void localCatcherIsAlwaysFine() {
        assertThatCode(() -> SmtpEmailSender.checkSafe("localhost", new MailRouting("f", null, false)))
                .doesNotThrowAnyException();
        assertThatCode(() -> SmtpEmailSender.checkSafe("mailpit", new MailRouting("f", null, false)))
                .doesNotThrowAnyException();
    }
}
