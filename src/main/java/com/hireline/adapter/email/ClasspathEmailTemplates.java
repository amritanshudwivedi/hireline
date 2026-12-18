package com.hireline.adapter.email;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.hireline.core.email.EmailKind;
import com.hireline.core.email.EmailTemplate;
import com.hireline.core.port.EmailTemplates;

/** Templates live in src/main/resources/email/<kind>.txt. */
@Component
class ClasspathEmailTemplates implements EmailTemplates {

    @Override
    public EmailTemplate load(EmailKind kind) {
        try {
            return EmailTemplate.parse(new ClassPathResource("email/" + kind.templateName() + ".txt")
                    .getContentAsString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("No email template for " + kind, e);
        }
    }
}
