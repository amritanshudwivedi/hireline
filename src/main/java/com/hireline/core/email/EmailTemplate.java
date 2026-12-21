package com.hireline.core.email;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A plain-text email template we wrote (never AI text, design rule 11).
 * The first line is "Subject: ...", then a blank line, then the body. {{name}} marks a value.
 */
public final class EmailTemplate {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{(\\w+)}}");

    private final String subject;
    private final String body;

    private EmailTemplate(String subject, String body) {
        this.subject = subject;
        this.body = body;
    }

    public static EmailTemplate parse(String text) {
        String normalized = text.replace("\r\n", "\n");
        if (!normalized.startsWith("Subject: ") || !normalized.contains("\n\n")) {
            throw new IllegalArgumentException("A template starts with 'Subject: ...' and a blank line");
        }
        int end = normalized.indexOf('\n');
        return new EmailTemplate(normalized.substring("Subject: ".length(), end).strip(),
                normalized.substring(normalized.indexOf("\n\n") + 2));
    }

    /** Every placeholder needs a value. Values put in the subject lose line breaks (no header injection). */
    public Rendered render(Map<String, String> values) {
        return new Rendered(fill(subject, values).replaceAll("[\\r\\n]+", " "), fill(body, values));
    }

    public record Rendered(String subject, String body) {
    }

    /** The HTML part from the same template and values (EmailHtml): only the template shapes it, values stay text. */
    public String renderHtml(Map<String, String> values, String baseUrl) {
        return EmailHtml.fromTemplate(fill(subject, values).replaceAll("[\\r\\n]+", " "), body, values, baseUrl);
    }

    private static String fill(String text, Map<String, String> values) {
        Matcher matcher = PLACEHOLDER.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String value = values.get(matcher.group(1));
            if (value == null) {
                throw new IllegalArgumentException("No value for {{" + matcher.group(1) + "}}");
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        return matcher.appendTail(out).toString();
    }
}
