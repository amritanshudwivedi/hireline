package com.hireline.core.email;

/** Each kind has a template file: email/<kind in lower-kebab-case>.txt. */
public enum EmailKind {
    THANK_YOU;

    public String templateName() {
        return name().toLowerCase().replace('_', '-');
    }
}
