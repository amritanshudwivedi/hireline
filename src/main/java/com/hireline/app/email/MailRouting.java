package com.hireline.app.email;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.hireline.core.email.EmailMessage;
import com.hireline.core.email.OutgoingEmail;

/**
 * Where emails really go. With redirectTo set, every email goes to that one address with a +tag for the
 * candidate (you+c21@example.com), marked with who it was meant for, so a demo never writes to a real candidate.
 */
@ConfigurationProperties("hireline.mail")
public record MailRouting(String from, String redirectTo, boolean allowRealRecipients) {

    /** you@example.com → you+c21@example.com; an address that already has a +tag keeps its tag and gets -c21 added. */
    static String tagged(String address, long candidateId) {
        int at = address.lastIndexOf('@');
        if (at <= 0) {
            return address;
        }
        String local = address.substring(0, at);
        String tag = "c" + candidateId;
        return local + (local.contains("+") ? "-" : "+") + tag + address.substring(at);
    }

    public boolean redirects() {
        return redirectTo != null && !redirectTo.isBlank();
    }

    public OutgoingEmail route(EmailMessage message) {
        if (!redirects()) {
            return new OutgoingEmail(message.toAddress(), message.subject(), message.body(), message.html());
        }
        return new OutgoingEmail(tagged(redirectTo.strip(), message.candidateId()),
                "[to: " + message.toAddress() + "] " + message.subject(),
                "In production this email would go to " + message.toAddress() + ".\n"
                        + "-------------------------------------------------------\n\n" + message.body(),
                message.html() == null ? null : com.hireline.core.email.EmailHtml.withNotice(message.html(),
                        "In production this email would go to " + message.toAddress() + "."));
    }
}
