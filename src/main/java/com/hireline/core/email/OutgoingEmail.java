package com.hireline.core.email;

/** What the mail server receives. */
public record OutgoingEmail(String to, String subject, String body) {
}
