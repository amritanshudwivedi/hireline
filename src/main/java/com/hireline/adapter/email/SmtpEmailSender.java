package com.hireline.adapter.email;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

import java.util.Set;

import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import com.hireline.app.email.MailRouting;
import com.hireline.core.email.EmailRejectedException;
import com.hireline.core.email.EmailServerUnavailableException;
import com.hireline.core.email.OutgoingEmail;

import jakarta.mail.SendFailedException;
import com.hireline.core.port.EmailSender;

/**
 * SMTP: Mailpit locally, or a real server such as Gmail. A real server is refused at startup
 * unless every email is redirected to one address or real recipients are allowed on purpose:
 * sample resumes have made-up addresses, and a made-up address can still belong to a stranger.
 */
@Component
@EnableConfigurationProperties(MailRouting.class)
class SmtpEmailSender implements EmailSender {

    static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "mailpit");

    private final JavaMailSender mail;
    private final MailRouting routing;

    SmtpEmailSender(JavaMailSender mail, MailRouting routing, MailProperties smtp) {
        checkSafe(smtp.getHost(), routing);
        this.mail = mail;
        this.routing = routing;
    }

    static void checkSafe(String host, MailRouting routing) {
        boolean local = host == null || LOCAL_HOSTS.contains(host.strip().toLowerCase());
        if (!local && !routing.redirects() && !routing.allowRealRecipients()) {
            throw new IllegalStateException("MAIL_HOST " + host + " is a real mail server. Set MAIL_REDIRECT_TO to "
                    + "send every email to one address, or MAIL_ALLOW_REAL_RECIPIENTS=true to email candidates.");
        }
    }

    @Override
    public void send(OutgoingEmail email) {
        // Multipart: the plain text and the HTML part, both made from our template when the email was queued.
        MimeMessage message = mail.createMimeMessage();
        MimeMessageHelper helper;
        try {
            helper = new MimeMessageHelper(message, true, "UTF-8");
            // A sender address that does not parse is our setting, not this email's fault: the emails wait and are
            // retried once MAIL_FROM is fixed, as when the server is down.
            helper.setFrom(routing.from());
            helper.setSubject(email.subject());
            if (email.html() == null) {
                helper.setText(email.body()); // queued before HTML emails
            } else {
                helper.setText(email.body(), email.html());
            }
        } catch (MessagingException e) {
            throw new EmailServerUnavailableException("Could not build the email (check MAIL_FROM): " + e.getMessage(), e);
        }
        try {
            helper.setTo(email.to());
        } catch (MessagingException e) {
            // With a redirect the address is our own setting (MAIL_REDIRECT_TO): hold for a retry, as for MAIL_FROM.
            if (routing.redirects()) {
                throw new EmailServerUnavailableException("Could not use MAIL_REDIRECT_TO: " + e.getMessage(), e);
            }
            throw new EmailRejectedException("Recipient address refused: " + e.getMessage(), e);
        }
        try {
            mail.send(message);
        } catch (MailException e) {
            throw classify(e);
        }
    }

    /**
     * Turns Spring's mail errors into the two cases the sender acts on. A refused recipient address
     * is this email's problem; anything else (connection, timeout, login, a "try later" reply)
     * means the server cannot take email right now.
     */
    static RuntimeException classify(MailException e) {
        if (e instanceof MailAuthenticationException) {
            return new EmailServerUnavailableException("Mail server rejected the login: " + e.getMessage(), e);
        }
        if (e instanceof MailSendException send) {
            for (Exception cause : send.getFailedMessages().values()) {
                if (cause instanceof SendFailedException failed && failed.getInvalidAddresses() != null
                        && failed.getInvalidAddresses().length > 0) {
                    return new EmailRejectedException("Recipient refused: " + failed.getMessage(), e);
                }
            }
        }
        return new EmailServerUnavailableException("Mail server unavailable: " + e.getMessage(), e);
    }
}
