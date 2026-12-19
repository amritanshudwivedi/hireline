package com.hireline.app.candidate;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.RoundFeedback;
import com.hireline.core.candidate.Stage;
import com.hireline.core.port.BookingRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.RoundFeedbackRepository;
import com.hireline.core.port.StageEventRepository;
import com.hireline.core.scheduling.RoundStatus;

/**
 * The recruiter saves the interviewer's feedback on the human round the candidate is in. Not a move: the stage
 * does not change. The interviewer is the one picked for the round (its booking, else the move into it).
 */
@Service
public class SaveRoundFeedback {

    private final CandidateRepository candidates;
    private final RoundFeedbackRepository feedback;
    private final BookingRepository bookings;
    private final StageEventRepository events;

    public SaveRoundFeedback(CandidateRepository candidates, RoundFeedbackRepository feedback,
                             BookingRepository bookings, StageEventRepository events) {
        this.candidates = candidates;
        this.feedback = feedback;
        this.bookings = bookings;
        this.events = events;
    }

    /** @param round the round the recruiter saw the candidate in: refused if they have moved since */
    public RoundFeedback save(long candidateId, Stage round, String text) {
        Candidate candidate = candidates.find(candidateId)
                .orElseThrow(() -> new InvalidInputException("No candidate " + candidateId));
        if (candidate.stage() != round) {
            throw new InvalidInputException("The candidate has moved since you opened the page. Reload it and try again.");
        }
        if (!RoundStatus.isHumanRound(round)) {
            throw new InvalidInputException("Feedback is for a round run by an interviewer (Round 2 and later).");
        }
        String trimmed = text == null ? "" : text.strip();
        if (trimmed.isEmpty()) {
            throw new InvalidInputException("Write the interviewer's feedback first.");
        }
        if (trimmed.length() > RoundFeedback.MAX_LENGTH) {
            throw new InvalidInputException("Feedback is over " + RoundFeedback.MAX_LENGTH + " characters.");
        }
        return feedback.add(candidateId, round, interviewer(candidateId, round), trimmed);
    }

    private Long interviewer(long candidateId, Stage round) {
        return bookings.findByCandidate(candidateId).stream()
                .filter(b -> b.forStage() == round)
                .map(b -> (Long) b.interviewerId())
                .findFirst()
                .orElseGet(() -> events.findByCandidate(candidateId).stream()
                        .map(logged -> logged.event())
                        .filter(e -> e.to() == round && e.interviewerId() != null)
                        .reduce((first, second) -> second)
                        .map(e -> e.interviewerId())
                        .orElse(null));
    }
}
