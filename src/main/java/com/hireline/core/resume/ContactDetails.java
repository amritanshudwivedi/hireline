package com.hireline.core.resume;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Contact details that code can find reliably, so the AI is not asked for them. */
public final class ContactDetails {

    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)*\\.[A-Za-z]{2,}");

    private ContactDetails() {
    }

    /** First email address in the text. */
    public static Optional<String> findEmail(String text) {
        Matcher m = EMAIL.matcher(text == null ? "" : text);
        return m.find() ? Optional.of(m.group().toLowerCase()) : Optional.empty();
    }
}
