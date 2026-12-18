package com.hireline.core.interview;

import java.time.Instant;
import java.util.List;

/**
 * An AI role-play interview reached through a private link.
 *
 * @param awaitingBuyer      the candidate's message is in and the AI buyer's reply is being written;
 *                           no new message is accepted meanwhile
 * @param manipulationNote   why the interview was flagged (the quote), or null
 * @param endedBy            who ended it: the candidate, or a limit; null until it ends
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
        String model,
        EndedBy endedBy) {

    public Interview {
        transcript = transcript == null ? List.of() : List.copyOf(transcript);
        skillScores = skillScores == null ? List.of() : List.copyOf(skillScores);
        decisionReasons = decisionReasons == null ? List.of() : List.copyOf(decisionReasons);
    }

    public long candidateTurns() {
        return transcript.stream().filter(turn -> turn.speaker() == TranscriptTurn.Speaker.CANDIDATE).count();
    }

    /** True once the buyer has raised the price objection: from then on the candidate may finish. */
    public boolean objectionRaised() {
        return transcript.stream().anyMatch(turn -> turn.speaker() == TranscriptTurn.Speaker.BUYER
                && turn.stage() != null && turn.stage().ordinal() >= InterviewStage.OBJECTION_PRICE.ordinal());
    }

    /** True if the candidate answered a buyer line from this part of the call (null: every part). */
    public boolean reached(InterviewStage stage) {
        if (stage == null) {
            return candidateTurns() > 0;
        }
        boolean stageStarted = false;
        for (TranscriptTurn turn : transcript) {
            if (turn.speaker() == TranscriptTurn.Speaker.BUYER && turn.stage() == stage) {
                stageStarted = true;
            } else if (stageStarted && turn.speaker() == TranscriptTurn.Speaker.CANDIDATE) {
                return true;
            }
        }
        return false;
    }

    /** Everything the candidate wrote, for checking quotes. */
    public String candidateText() {
        return String.join("\n", transcript.stream()
                .filter(turn -> turn.speaker() == TranscriptTurn.Speaker.CANDIDATE)
                .map(TranscriptTurn::text)
                .toList());
    }
}
