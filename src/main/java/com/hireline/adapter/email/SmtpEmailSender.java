package com.hireline.adapter.email;

import java.util.Set;

import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import com.hireline.app.email.MailRouting;
import com.hireline.core.email.OutgoingEmail;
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
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(routing.from());
        message.setTo(email.to());
        message.setSubject(email.subject());
        message.setText(email.body());
        mail.send(message);
    }
}
