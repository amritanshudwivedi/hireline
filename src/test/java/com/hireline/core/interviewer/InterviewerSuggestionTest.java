package com.hireline.core.interviewer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundOwner;

class InterviewerSuggestionTest {

    private final Interviewer kavya = new Interviewer(1, "Kavya Menon", "Sales manager",
            "SMB deals, discovery calls, mock deal reviews, coaching SDRs", true);
    private final Interviewer vikas = new Interviewer(2, "Vikas Rao", "Sales manager", "Enterprise renewals", true);
    private final Interviewer rohan = new Interviewer(4, "Rohan Kapoor", "Regional head of sales",
            "Territory planning, final-round decisions, hiring bar", true);
    private final Interviewer ishaan = new Interviewer(7, "Ishaan Malhotra", "Senior SDR",
            "Cold calling, objection handling, mock cold calls", true);
    private final List<Interviewer> people = List.of(kavya, vikas, rohan, ishaan);

    @Test
    void roleFitComesFirstThenSkillsThenTheLeastBusy() {
        Round dealReview = round("Sales manager", "Runs a mock deal review with discovery questions");
        List<InterviewerSuggestion.Ranked> ranked = InterviewerSuggestion.rank(dealReview, people, Map.of(1L, 3, 2L, 0));
        // Kavya and Vikas both fit the role; Kavya's skills match the round, so she leads despite a busier week.
        assertThat(ranked).extracting(r -> r.interviewer().name())
                .containsExactly("Kavya Menon", "Vikas Rao", "Ishaan Malhotra", "Rohan Kapoor");
        assertThat(ranked.getFirst().reason())
                .isEqualTo("Kavya Menon: Sales manager, matches the round; skills: deal, discovery, mock, review; "
                        + "3 interviews in the next 7 days");

        // Same fit and skills: the less busy one first.
        Round generic = round("Sales manager", "Final conversation");
        assertThat(InterviewerSuggestion.rank(generic, List.of(kavya, vikas), Map.of(1L, 2, 2L, 1)))
                .extracting(r -> r.interviewer().name()).containsExactly("Vikas Rao", "Kavya Menon");
    }

    @Test
    void roleFitUsesTheSameWordsRuleAsBefore() {
        assertThat(InterviewerSuggestion.roleFits(round("Senior SDR", ""), ishaan)).isTrue();
        assertThat(InterviewerSuggestion.roleFits(round("sales manager", ""), kavya)).isTrue();
        assertThat(InterviewerSuggestion.roleFits(round("Head of sales", ""), rohan)).isTrue();
        assertThat(InterviewerSuggestion.roleFits(round("Finance partner", ""), kavya)).isFalse();
        assertThat(InterviewerSuggestion.roleFits(round(null, ""), kavya)).isFalse();

        // Nobody fits: still ranked (least busy first), and the reason says the role does not match.
        var ranked = InterviewerSuggestion.rank(round("Finance partner", ""), List.of(kavya, rohan), Map.of(1L, 1));
        assertThat(ranked.getFirst().interviewer()).isEqualTo(rohan);
        assertThat(ranked.getFirst().reason()).contains("not the role the round asks for").endsWith("no interviews in the next 7 days");
    }

    private static Round round(String ownerRole, String checks) {
        return new Round("Round", RoundOwner.HUMAN, ownerRole, checks);
    }
}
