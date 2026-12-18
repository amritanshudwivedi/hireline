package com.hireline.core.interview;

import static com.hireline.core.profile.Importance.MUST;
import static com.hireline.core.profile.Importance.NICE;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class InterviewDecisionTest {

    @Test
    void allThreeOrAboveWithAverageFourAdvances() {
        var result = InterviewDecision.decide(List.of(s("Discovery", MUST, 4), s("Objections", MUST, 4), s("Value", NICE, 5)), false);
        assertThat(result.decision()).isEqualTo(Decision.ADVANCE);
    }

    @Test
    void mustHaveBelowThreeRejects() {
        var result = InterviewDecision.decide(List.of(s("Discovery", MUST, 2), s("Value", NICE, 5)), false);
        assertThat(result.decision()).isEqualTo(Decision.REJECT);
        assertThat(result.reasons()).containsExactly("Must-have below 3: Discovery (2)");
    }

    @Test
    void averageBelowFourOrWeakNiceToHaveIsBorderline() {
        assertThat(InterviewDecision.decide(List.of(s("Discovery", MUST, 3), s("Value", NICE, 4)), false).decision())
                .isEqualTo(Decision.BORDERLINE);
        assertThat(InterviewDecision.decide(List.of(s("Discovery", MUST, 5), s("Value", NICE, 2)), false).decision())
                .isEqualTo(Decision.BORDERLINE);
    }

    @Test
    void unverifiedMustHaveNeverRejectsAndNeverAdvances() {
        SkillScore lowButUnverified = new SkillScore("Discovery", MUST, 1, "made up", "", false, false);
        assertThat(InterviewDecision.decide(List.of(lowButUnverified, s("Value", NICE, 5)), false).decision())
                .isEqualTo(Decision.BORDERLINE);

        SkillScore highButUnverified = new SkillScore("Discovery", MUST, 5, "made up", "", false, false);
        var result = InterviewDecision.decide(List.of(highButUnverified, s("Value", NICE, 5)), false);
        assertThat(result.decision()).isEqualTo(Decision.BORDERLINE);
        assertThat(result.reasons().getFirst()).startsWith("Evidence not found for: Discovery");
    }

    @Test
    void mustHaveTheCandidateNeverShowedCountsAsOneAndRejects() {
        SkillScore notShown = new SkillScore("Objections", MUST, 1, "", "never came up", false, false);
        assertThat(notShown.notShown()).isTrue();
        assertThat(InterviewDecision.decide(List.of(notShown, s("Value", NICE, 5)), false).decision())
                .isEqualTo(Decision.REJECT);
    }

    @Test
    void mustHaveALimitCutOffIsBorderlineNotReject() {
        SkillScore cutOff = SkillScore.notReached(new Skill("Objections", MUST, "", InterviewStage.CHALLENGE_1, null),
                EndedBy.TIME_LIMIT);
        assertThat(cutOff.score()).isNull();
        assertThat(cutOff.countedScore()).isNull();

        var result = InterviewDecision.decide(List.of(s("Discovery", MUST, 5), cutOff, s("Value", NICE, 5)), false);
        assertThat(result.decision()).isEqualTo(Decision.BORDERLINE); // neither reject nor advance
        assertThat(result.reasons()).containsExactly("Not reached before the interview hit its limit: Objections.");

        // A must-have the candidate did reach still rejects below 3.
        assertThat(InterviewDecision.decide(List.of(s("Discovery", MUST, 2), cutOff), false).decision())
                .isEqualTo(Decision.REJECT);
    }

    @Test
    void suspectedManipulationCanNeverAdvance() {
        var result = InterviewDecision.decide(List.of(s("Discovery", MUST, 5), s("Value", NICE, 5)), true);
        assertThat(result.decision()).isEqualTo(Decision.BORDERLINE);
        assertThat(result.reasons()).anyMatch(r -> r.contains("instruct the AI"));
        // ...but it does not shield a clear reject.
        assertThat(InterviewDecision.decide(List.of(s("Discovery", MUST, 1)), true).decision()).isEqualTo(Decision.REJECT);
    }

    private static SkillScore s(String skill, com.hireline.core.profile.Importance importance, int score) {
        return new SkillScore(skill, importance, score, "quote", "", true, false);
    }
}
