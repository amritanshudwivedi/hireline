package com.hireline.adapter.email;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;

import com.hireline.core.email.EmailRejectedException;
import com.hireline.core.email.EmailServerUnavailableException;

import jakarta.mail.Address;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.InternetAddress;

class SmtpErrorClassificationTest {

    @Test
    void loginRejectedMeansTheServerIsUnavailable() {
        assertThat(SmtpEmailSender.classify(new MailAuthenticationException("535 Username and Password not accepted")))
                .isInstanceOf(EmailServerUnavailableException.class);
    }

    @Test
    void connectionFailureMeansTheServerIsUnavailable() {
        assertThat(SmtpEmailSender.classify(new MailSendException("Mail server connection failed",
                new MessagingException("Connection refused"))))
                .isInstanceOf(EmailServerUnavailableException.class);
    }

    @Test
    void refusedRecipientIsThisEmailsProblem() throws Exception {
        Address[] invalid = {new InternetAddress("nobody@example.com")};
        var refused = new SendFailedException("550 No such user", null, new Address[0], new Address[0], invalid);

        assertThat(SmtpEmailSender.classify(new MailSendException(Map.of(new Object(), refused))))
                .isInstanceOf(EmailRejectedException.class);
    }
}
