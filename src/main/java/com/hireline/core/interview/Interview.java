package com.hireline.core.interview;

import java.time.Instant;
import java.util.List;

/**
 * An AI role-play interview reached through a private link.
 *
 * @param awaitingBuyer      the candidate's message is in and the AI buyer's reply is being written;
 *                           no new message is accepted meanwhile
 * @param manipulationNote   why the interview was flagged (the quote), or null
 */
public record Interview(
        long id,
        long candidateId,
        String token,
        InterviewStatus status,
        String rubricVersion,
        List<TranscriptTurn> transcript,
        boolean awaitingBuyer,
        Instant expiresAt,
        Instant startedAt,
        Instant completedAt,
        ScoringStatus scoringStatus,
        String scoringError,
        List<SkillScore> skillScores,
        RoundOneSummary summary,
        Decision decision,
        List<String> decisionReasons,
        boolean manipulationSuspected,
        String manipulationNote,
        String promptVersion,
        String model) {

    public Interview {
        transcript = transcript == null ? List.of() : List.copyOf(transcript);
        skillScores = skillScores == null ? List.of() : List.copyOf(skillScores);
        decisionReasons = decisionReasons == null ? List.of() : List.copyOf(decisionReasons);
    }

    public long candidateTurns() {
        return transcript.stream().filter(turn -> turn.speaker() == TranscriptTurn.Speaker.CANDIDATE).count();
    }

    /** Everything the candidate wrote, for checking quotes. */
    public String candidateText() {
        return String.join("\n", transcript.stream()
                .filter(turn -> turn.speaker() == TranscriptTurn.Speaker.CANDIDATE)
                .map(TranscriptTurn::text)
                .toList());
    }
}
