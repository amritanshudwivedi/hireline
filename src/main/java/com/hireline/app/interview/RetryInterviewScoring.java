package com.hireline.app.interview;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.port.InterviewRepository;

/** The recruiter tries failed interview scoring again; it runs in the background like the first time. */
@Service
public class RetryInterviewScoring {

    private final InterviewRepository interviews;
    private final ScoreInterview scorer;

    public RetryInterviewScoring(InterviewRepository interviews, ScoreInterview scorer) {
        this.interviews = interviews;
        this.scorer = scorer;
    }

    public void retry(long interviewId) {
        if (!interviews.restartFailedScoring(interviewId)) {
            throw new InvalidInputException("Only failed scoring can be tried again.");
        }
        scorer.scoreInBackground(interviewId);
    }
}
