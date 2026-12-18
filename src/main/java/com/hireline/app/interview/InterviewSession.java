package com.hireline.app.interview;

import java.time.Instant;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.interview.CandidateInput;
import com.hireline.core.interview.EndedBy;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.InterviewStage;
import com.hireline.core.interview.InterviewStatus;
import com.hireline.core.interview.Rubric;
import com.hireline.core.interview.TranscriptTurn;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.RubricLibrary;

/**
 * The candidate's side of the role-play, reached by the private link. Code enforces every limit:
 * one message at a time, at most maxCandidateTurns messages, at most maxDuration; then the interview
 * ends and is scored in the background.
 */
@Service
public class InterviewSession {

    private final InterviewRepository interviews;
    private final RubricLibrary rubrics;
    private final BuyerTurn buyer;
    private final ScoreInterview scorer;
    private final InterviewSettings settings;

    public InterviewSession(InterviewRepository interviews, RubricLibrary rubrics, BuyerTurn buyer,
                            ScoreInterview scorer, InterviewSettings settings) {
        this.interviews = interviews;
        this.rubrics = rubrics;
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

    public Rubric rubric(Interview interview) {
        return rubrics.load(interview.rubricVersion());
    }

    public void start(String token, boolean consent) {
        Interview interview = existing(token);
        if (!consent) {
            throw new InvalidInputException("Please confirm you have read how this works.");
        }
        Rubric rubric = rubric(interview);
        if (!interviews.start(interview.id(),
                TranscriptTurn.scriptedBuyer(rubric.opening(), InterviewStage.OPENING, false, Instant.now()))) {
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
