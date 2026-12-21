package com.hireline.app.email;

import java.time.Duration;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.HireVerdict;
import com.hireline.core.candidate.Stage;
import com.hireline.core.email.EmailKind;
import com.hireline.core.interview.Decision;
import com.hireline.core.interviewer.Interviewer;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;

/**
 * Emails to the recruiter when something waits on them (rule 11: template, outbox, the same redirect rules), sent at
 * once: an interviewer sent their verdict, or an AI interview was scored. About the candidate, so each sits on their
 * page; not a stage email, no candidate link. Only what the recruiter needs to act: no notes, scores or quotes (those
 * stay on the candidate's page). Queuing one never breaks the action that caused it (logged).
 */
@Service
public class RecruiterAlerts {

    private static final Logger log = LoggerFactory.getLogger(RecruiterAlerts.class);

    private final QueueEmail queueEmail;
    private final CandidateRepository candidates;
    private final GoalRepository goals;
    private final String recruiterEmail;
    private final String publicBaseUrl;

    public RecruiterAlerts(QueueEmail queueEmail, CandidateRepository candidates, GoalRepository goals,
                           @Value("${hireline.recruiter-email}") String recruiterEmail,
                           @Value("${hireline.public-base-url}") String publicBaseUrl) {
        this.queueEmail = queueEmail;
        this.candidates = candidates;
        this.goals = goals;
        this.recruiterEmail = recruiterEmail;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    }

    public void verdictIn(Candidate candidate, Stage round, Interviewer interviewer, HireVerdict verdict) {
        send(candidate, EmailKind.INTERVIEWER_VERDICT, Map.of(
                "interviewerName", interviewer.name(),
                "roundNumber", String.valueOf(round.roundNumber()),
                "verdict", verdict.label()));
    }

    /** @param flagged the manipulation flag (code's phrase check or the AI scorer), which blocks advance */
    public void interviewScored(long candidateId, Decision decision, boolean flagged) {
        java.util.Optional<Candidate> found;
        try {
            found = candidates.find(candidateId); // inside the guard too: a failed lookup must not fail the scoring
        } catch (RuntimeException e) {
            log.warn("Could not queue the INTERVIEW_SCORED email to the recruiter for candidate {}", candidateId, e);
            return;
        }
        found.ifPresent(candidate -> send(candidate, EmailKind.INTERVIEW_SCORED, Map.of(
                "decision", switch (decision) {
                    case ADVANCE -> "Advance";
                    case BORDERLINE -> "Borderline: your call";
                    case REJECT -> "Reject";
                },
                "flag", flagged ? "Flagged: read the transcript before you decide" : "Nothing found")));
    }

    private void send(Candidate candidate, EmailKind kind, Map<String, String> details) {
        try {
            String role = goals.find(candidate.goalId()).map(goal -> goal.role()).orElse("the role");
            Map<String, String> values = new java.util.HashMap<>(details);
            values.put("candidateName", candidate.name());
            values.put("role", role);
            values.put("candidatePage", publicBaseUrl + "/candidates/" + candidate.id());
            queueEmail.queue(candidate.id(), recruiterEmail, kind, null, values, Duration.ZERO);
        } catch (RuntimeException e) {
            log.warn("Could not queue the {} email to the recruiter for candidate {}", kind, candidate.id(), e);
        }
    }
}
