package com.hireline.app.email;

import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.Stage;
import com.hireline.core.email.EmailKind;
import com.hireline.core.email.EmailMessage;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.InterviewStatus;
import com.hireline.core.email.EmailStatus;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.EmailOutbox;
import com.hireline.core.port.InterviewRepository;

/**
 * The recruiter sends a FAILED email again, e.g. after fixing the mail settings. A stage email (invite,
 * next round, rejection) goes again only if it still applies:
 * <ul>
 *   <li>the candidate is still in the stage it was for (no "next round" for someone rejected since);</li>
 *   <li>it is the newest email of its kind for them (no second rejection after a reject, undo and reject);</li>
 *   <li>an invite only while the candidate's latest interview is still open (no dead link).</li>
 * </ul>
 */
@Service
public class RetryEmail {

    private final EmailOutbox outbox;
    private final CandidateRepository candidates;
    private final InterviewRepository interviews;

    public RetryEmail(EmailOutbox outbox, CandidateRepository candidates, InterviewRepository interviews) {
        this.outbox = outbox;
        this.candidates = candidates;
        this.interviews = interviews;
    }

    public void retry(long candidateId, long emailId) {
        List<EmailMessage> all = outbox.findByCandidate(candidateId);
        EmailMessage email = all.stream().filter(e -> e.id() == emailId).findFirst()
                .orElseThrow(() -> new InvalidInputException("No such email for this candidate."));
        if (email.status() != EmailStatus.FAILED) {
            throw new InvalidInputException("Only a failed email can be sent again.");
        }
        Stage stillIn = email.kind().isStageEmail() ? email.forStage() : null;
        if (email.kind().isStageEmail()) {
            Candidate candidate = candidates.find(candidateId).orElseThrow();
            if (stillIn == null || candidate.stage() != stillIn) {
                throw new InvalidInputException(notSentAgain(stillIn, candidate.stage()));
            }
            if (all.stream().anyMatch(e -> e.kind() == email.kind() && e.id() > email.id())) {
                throw new InvalidInputException("Not sent again: a newer email of this kind exists for this candidate.");
            }
            if (email.kind() == EmailKind.INTERVIEW_INVITE && !latestInterviewOpen(candidateId)) {
                throw new InvalidInputException("Not sent again: this invite's interview is no longer open. "
                        + "Invite the candidate again instead.");
            }
        }
        if (!outbox.requeueFailed(candidateId, emailId, stillIn)) { // moved or re-queued meanwhile
            throw new InvalidInputException("Not sent again: the candidate or the email changed meanwhile. "
                    + "Check the page and try again.");
        }
    }

    private boolean latestInterviewOpen(long candidateId) {
        return interviews.findByCandidate(candidateId).stream().max(Comparator.comparingLong(Interview::id))
                .map(i -> i.status() == InterviewStatus.PENDING || i.status() == InterviewStatus.IN_PROGRESS)
                .orElse(false);
    }

    static String notSentAgain(Stage emailFor, Stage now) {
        return "Not sent again: this email was for " + (emailFor == null ? "an earlier stage" : label(emailFor))
                + ", and the candidate is now in " + label(now) + ".";
    }

    static String label(Stage stage) {
        return stage.isRound() ? "round " + stage.roundNumber() : stage.name().toLowerCase();
    }
}
