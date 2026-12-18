package com.hireline.core.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.Test;

class EmailTemplateTest {

    private static final EmailTemplate TEMPLATE = EmailTemplate.parse("""
            Subject: Thanks for applying: {{role}}

            Hi {{name}},
            Costs $5 for {{role}}.
            """);

    @Test
    void fillsSubjectAndBody() {
        EmailTemplate.Rendered email = TEMPLATE.render(Map.of("role", "Account Executive", "name", "Asha $1"));

        assertThat(email.subject()).isEqualTo("Thanks for applying: Account Executive");
        assertThat(email.body()).isEqualTo("Hi Asha $1,\nCosts $5 for Account Executive.\n");
    }

    @Test
    void missingValueIsAnError() {
        assertThatThrownBy(() -> TEMPLATE.render(Map.of("role", "AE")))
                .hasMessageContaining("{{name}}");
    }

    @Test
    void lineBreaksCannotReachTheSubject() {
        EmailTemplate.Rendered email = TEMPLATE.render(Map.of("role", "AE\r\nBcc: everyone@example.com", "name", "x"));

        assertThat(email.subject()).doesNotContain("\n").doesNotContain("\r")
                .isEqualTo("Thanks for applying: AE Bcc: everyone@example.com");
    }

    @Test
    void templateMustStartWithASubject() {
        assertThatThrownBy(() -> EmailTemplate.parse("Hello {{name}}")).hasMessageContaining("Subject");
    }
}
