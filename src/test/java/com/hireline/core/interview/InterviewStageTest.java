package com.hireline.core.interview;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class InterviewStageTest {

    @Test
    void tenTurnScriptMovesThroughEveryPartInOrder() {
        assertThat(IntStream.rangeClosed(1, 9).mapToObj(n -> InterviewStage.afterCandidateMessage(n, 10)).toList())
                .containsExactly(InterviewStage.EXPLORE, InterviewStage.EXPLORE, InterviewStage.EXPLORE,
                        InterviewStage.CHALLENGE_1, InterviewStage.CHALLENGE_1,
                        InterviewStage.CHALLENGE_2, InterviewStage.CHALLENGE_2,
                        InterviewStage.CLOSE, InterviewStage.CLOSE);
    }

    @Test
    void namesFromBeforeStep5cStillRead() {
        assertThat(InterviewStage.of("DISCOVERY")).isEqualTo(InterviewStage.EXPLORE);
        assertThat(InterviewStage.of("OBJECTION_PRICE")).isEqualTo(InterviewStage.CHALLENGE_1);
        assertThat(InterviewStage.of("OBJECTION_TIMING")).isEqualTo(InterviewStage.CHALLENGE_2);
        assertThat(InterviewStage.of("CLOSING")).isEqualTo(InterviewStage.CLOSE);
        assertThat(InterviewStage.of("challenge_1")).isEqualTo(InterviewStage.CHALLENGE_1);
    }
}
