package com.hireline.core.resume;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class QuoteCheckTest {

    private static final String RESUME = """
            Experience
            - Booked 45 qualified meetings per quarter through cold calls
              and cold email sequences.
            Languages: English (fluent), Hindi
            """;

    @Test
    void findsAnExactQuote() {
        assertThat(QuoteCheck.isInResume("Languages: English (fluent), Hindi", RESUME)).isTrue();
    }

    @Test
    void toleratesLineBreaksBulletsCaseAndCurlyQuotes() {
        assertThat(QuoteCheck.isInResume("booked 45 qualified meetings per quarter through cold calls and cold email sequences",
                RESUME)).isTrue();
        assertThat(QuoteCheck.isInResume("“English (fluent)”", RESUME)).isTrue();
    }

    @Test
    void rejectsInventedOrParaphrasedEvidence() {
        assertThat(QuoteCheck.isInResume("Booked 60 qualified meetings per quarter", RESUME)).isFalse();
        assertThat(QuoteCheck.isInResume("Sold SaaS products to enterprise banks.", RESUME)).isFalse();
    }

    @Test
    void emptyQuoteProvesNothing() {
        assertThat(QuoteCheck.isInResume("", RESUME)).isFalse();
        assertThat(QuoteCheck.isInResume(" — ", RESUME)).isFalse();
        assertThat(QuoteCheck.isInResume(null, RESUME)).isFalse();
    }

    @Test
    void onlyVerifiedClaimsAreTrusted() {
        assertThat(new ResumeFact("CRM", Match.YES, "", "q", true, "v1", "m").isTrusted()).isTrue();
        assertThat(new ResumeFact("CRM", Match.YES, "", "q", false, "v1", "m").isTrusted()).isFalse();
        assertThat(new ResumeFact("CRM", Match.PARTIAL, "", "q", false, "v1", "m").isTrusted()).isFalse();
        assertThat(new ResumeFact("CRM", Match.NO, "", "", false, "v1", "m").isTrusted()).isTrue();
    }
}
