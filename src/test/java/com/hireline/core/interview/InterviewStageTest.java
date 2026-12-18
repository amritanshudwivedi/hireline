package com.hireline.core.interview;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class InterviewStageTest {

    @Test
    void tenTurnScriptMovesThroughEveryStageInOrder() {
        assertThat(IntStream.rangeClosed(1, 9).mapToObj(n -> InterviewStage.afterCandidateMessage(n, 10)).toList())
                .containsExactly(InterviewStage.DISCOVERY, InterviewStage.DISCOVERY, InterviewStage.DISCOVERY,
                        InterviewStage.OBJECTION_PRICE, InterviewStage.OBJECTION_PRICE,
                        InterviewStage.OBJECTION_TIMING, InterviewStage.OBJECTION_TIMING,
                        InterviewStage.CLOSING, InterviewStage.CLOSING);
    }
}
