package com.hireline.core.interview;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class InterviewEvidenceTest {

    private static final String SAID = "Sure, sounds good.\nHow do your reps track follow-ups today?";

    @Test
    void scoreOfTwoOrMoreNeedsAQuoteOfAtLeastFourWords() {
        assertThat(InterviewEvidence.isVerified(4, "Sure, sounds good.", SAID)).isFalse(); // found, but 3 words
        assertThat(InterviewEvidence.isVerified(2, "sounds good", SAID)).isFalse();
        assertThat(InterviewEvidence.isVerified(4, "How do your reps", SAID)).isTrue(); // 4 words, found
    }

    @Test
    void quoteMustStillBeTheCandidatesOwnWords() {
        assertThat(InterviewEvidence.isVerified(5, "We cut churn by half last year", SAID)).isFalse();
        assertThat(InterviewEvidence.isVerified(3, "", SAID)).isFalse();
    }

    @Test
    void aOneOnlyNeedsTheQuoteToBeFound() {
        assertThat(InterviewEvidence.isVerified(1, "sounds good", SAID)).isTrue();
    }
}
