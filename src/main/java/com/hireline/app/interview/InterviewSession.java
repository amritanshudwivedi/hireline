package com.hireline.app.interview;

import java.time.Instant;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.interview.CandidateInput;
import com.hireline.core.interview.EndedBy;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.InterviewStage;
import com.hireline.core.interview.InterviewStatus;
import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.interview.TranscriptTurn;
import com.hireline.core.port.InterviewRepository;

/**
 * The candidate's side of the role-play, reached by the private link. Code enforces every limit:
 * one message at a time, at most maxCandidateTurns messages, at most maxDuration; then the interview
 * ends and is scored in the background.
 */
@Service
public class InterviewSession {

    private final InterviewRepository interviews;
    private final InterviewSpecs specs;
    private final BuyerTurn buyer;
    private final ScoreInterview scorer;
    private final InterviewSettings settings;

    public InterviewSession(InterviewRepository interviews, InterviewSpecs specs, BuyerTurn buyer,
                            ScoreInterview scorer, InterviewSettings settings) {
        this.interviews = interviews;
        this.specs = specs;
        this.buyer = buyer;
        this.scorer = scorer;
        this.settings = settings;
    }

    /** The interview behind a link, after applying the time limit. Empty for an unknown link. */
    public java.util.Optional<Interview> open(String token) {
        return interviews.findByToken(token).map(interview -> {
            if (interview.status() == InterviewStatus.IN_PROGRESS
                    && interviews.isOverTime(interview.id(), settings.maxDuration())) {
                end(interview, EndedBy.TIME_LIMIT);
                return interviews.find(interview.id()).orElseThrow();
            }
            return interview;
        });
    }

    public InterviewSpec spec(Interview interview) {
        return specs.forInterview(interview);
    }

    public void start(String token, boolean consent) {
        Interview interview = existing(token);
        if (!consent) {
            throw new InvalidInputException("Please confirm you have read how this works.");
        }
        InterviewSpec spec = spec(interview);
        if (!interviews.start(interview.id(),
                TranscriptTurn.scriptedBuyer(spec.opening(), InterviewStage.OPENING, false, Instant.now()))) {
            throw new InvalidInputException("This link has already been used or has expired.");
        }
    }

    public void send(String token, String message) {
        Interview interview = open(token).orElseThrow(() -> new InvalidInputException("This link is not valid."));
        if (interview.status() != InterviewStatus.IN_PROGRESS) {
            throw new InvalidInputException("This interview has ended.");
        }
        String text = CandidateInput.clean(message);
        if (text.isEmpty()) {
            throw new InvalidInputException("Write a message first.");
        }
        if (text.length() > CandidateInput.MAX_LENGTH) {
            throw new InvalidInputException("Keep each message under " + CandidateInput.MAX_LENGTH + " characters.");
        }
        if (!interviews.addCandidateMessage(interview.id(), TranscriptTurn.candidate(text, Instant.now()))) {
            throw new InvalidInputException("Please wait for the reply before writing again.");
        }
        if (interview.candidateTurns() + 1 >= settings.maxCandidateTurns()) {
            end(interviews.find(interview.id()).orElseThrow(), EndedBy.TURN_LIMIT);
        } else {
            buyer.replyInBackground(interview.id());
        }
    }

    public void finish(String token) {
        Interview interview = existing(token);
        if (interview.status() != InterviewStatus.IN_PROGRESS) {
            return; // already ended: nothing to do
        }
        if (!interview.objectionRaised()) {
            // So nobody skips the objections, the must-have part. The time and turn limits still apply.
            throw new InvalidInputException("You can finish once the customer has raised an objection.");
        }
        end(interview, EndedBy.CANDIDATE);
    }

    /**
     * After an undo reopened an interview (MoveStage): one past its time or at its message limit ends and is scored as
     * it would have been; a message left waiting gets the buyer's reply. Call after the reopen is committed.
     */
    public void resume(long interviewId) {
        interviews.find(interviewId).filter(i -> i.status() == InterviewStatus.IN_PROGRESS).ifPresent(interview -> {
            if (interviews.isOverTime(interview.id(), settings.maxDuration())) {
                end(interview, EndedBy.TIME_LIMIT); // no paid reply for an interview whose time ran out
            } else if (interview.candidateTurns() >= settings.maxCandidateTurns()) {
                end(interview, EndedBy.TURN_LIMIT);
            } else if (interview.awaitingBuyer()) {
                buyer.replyInBackground(interview.id());
            }
        });
    }

    /** Ends a running interview: scored if the candidate said anything, otherwise expired. */
    void end(Interview interview, EndedBy endedBy) {
        if (interview.candidateTurns() == 0) {
            interviews.markExpired(interview.id());
        } else if (interviews.complete(interview.id(), endedBy)) {
            scorer.scoreInBackground(interview.id());
        }
    }

    private Interview existing(String token) {
        return interviews.findByToken(token).orElseThrow(() -> new InvalidInputException("This link is not valid."));
    }
}
