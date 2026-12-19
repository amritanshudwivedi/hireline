package com.hireline.app.pipeline;

import org.springframework.stereotype.Service;

import com.hireline.core.candidate.AiFactsStatus;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.interview.ScoringStatus;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.InterviewRepository;

/**
 * An estimate of recruiter time the AI saved on a goal: resumes it read and first-round interviews it ran and
 * scored, each times a fixed number of minutes from config. It is an estimate, and the page says so.
 */
@Service
public class HoursSaved {

    private final CandidateRepository candidates;
    private final InterviewRepository interviews;
    private final PipelineSettings settings;

    public HoursSaved(CandidateRepository candidates, InterviewRepository interviews, PipelineSettings settings) {
        this.candidates = candidates;
        this.interviews = interviews;
        this.settings = settings;
    }

    public record Estimate(int resumesRead, int minutesPerResume, int interviewsScored, int minutesPerInterview) {

        public double hours() {
            return (resumesRead * minutesPerResume + interviewsScored * minutesPerInterview) / 60.0;
        }
    }

    public Estimate estimate(long goalId) {
        int resumes = 0;
        int scored = 0;
        for (Candidate candidate : candidates.findByGoal(goalId)) {
            if (candidate.aiFactsStatus() == AiFactsStatus.DONE) {
                resumes++;
            }
            scored += (int) interviews.findByCandidate(candidate.id()).stream()
                    .filter(i -> i.scoringStatus() == ScoringStatus.DONE).count();
        }
        return new Estimate(resumes, settings.minutesPerResume(), scored, settings.minutesPerInterview());
    }
}
