package com.hireline.app.email;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.hireline.core.email.EmailMessage;
import com.hireline.core.email.OutgoingEmail;

/**
 * Where emails really go. With redirectTo set, every email goes to that one address,
 * marked with who it was meant for, so a demo never writes to a real candidate.
 */
@ConfigurationProperties("hireline.mail")
public record MailRouting(String from, String redirectTo, boolean allowRealRecipients) {

    public boolean redirects() {
        return redirectTo != null && !redirectTo.isBlank();
    }

    public OutgoingEmail route(EmailMessage message) {
        if (!redirects()) {
            return new OutgoingEmail(message.toAddress(), message.subject(), message.body());
        }
        return new OutgoingEmail(redirectTo.strip(),
                "[to: " + message.toAddress() + "] " + message.subject(),
                "In production this email would go to " + message.toAddress() + ".\n"
                        + "-------------------------------------------------------\n\n" + message.body());
    }
}
