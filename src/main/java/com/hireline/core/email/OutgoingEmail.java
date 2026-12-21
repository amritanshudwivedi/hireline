package com.hireline.core.email;

/** What the mail server receives. */
/** html: the HTML part, or null for plain text only (an email queued before HTML emails). */
public record OutgoingEmail(String to, String subject, String body, String html) {
}
