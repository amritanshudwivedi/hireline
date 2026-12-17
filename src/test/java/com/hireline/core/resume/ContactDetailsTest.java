package com.hireline.core.resume;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ContactDetailsTest {

    @Test
    void findsTheFirstEmail() {
        assertThat(ContactDetails.findEmail("Asha Verma\nAsha.Verma+jobs@Example.co.in | Bengaluru\nref: hr@corp.com"))
                .contains("asha.verma+jobs@example.co.in");
    }

    @Test
    void noEmailIsEmpty() {
        assertThat(ContactDetails.findEmail("Call me on 98765 43210")).isEmpty();
        assertThat(ContactDetails.findEmail(null)).isEmpty();
    }
}
