package com.hireline.app.interviewer;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.app.email.RecruiterAlerts;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.HireVerdict;
import com.hireline.core.candidate.RoundFeedback;
import com.hireline.core.candidate.Stage;
import com.hireline.core.interviewer.Interviewer;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.InterviewerRepository;
import com.hireline.core.port.RoundFeedbackRepository;

/**
 * An interviewer sends their feedback on a round they ran, from their own page: their verdict (required), notes and
 * the transcript (both optional). With a transcript, the AI summarizes it in the background; it never sets the
 * verdict. Saved as the round's feedback, so the recruiter sees "feedback in". Not a move: the stage does not change.
 */
@Service
public class SendRoundFeedback {

    private final InterviewerRepository interviewers;
    private final CandidateRepository candidates;
    private final RoundFeedbackRepository feedback;
    private final SummarizeRound summarize;
    private final RecruiterAlerts alerts;

    public SendRoundFeedback(InterviewerRepository interviewers, CandidateRepository candidates,
                             RoundFeedbackRepository feedback, SummarizeRound summarize, RecruiterAlerts alerts) {
        this.alerts = alerts;
        this.interviewers = interviewers;
        this.candidates = candidates;
        this.feedback = feedback;
        this.summarize = summarize;
    }

    /** @param round the round the interviewer saw the candidate in: refused if they have moved since */
    public RoundFeedback send(String token, long candidateId, Stage round, HireVerdict verdict, String notes,
                              String transcript) {
        Interviewer interviewer = interviewers.findByToken(token)
                .orElseThrow(() -> new InvalidInputException("This interviewer link is not valid."));
        Candidate candidate = candidates.find(candidateId)
                .filter(c -> c.stage() == round && interviewers.candidatesInTheirRounds(interviewer.id()).contains(c.id()))
                .orElseThrow(() -> new InvalidInputException(
                        "This candidate is no longer in your round. Reload the page to see your current rounds."));
        String cleanNotes = blankToNull(notes);
        String cleanTranscript = blankToNull(transcript);
        List<String> problems = new ArrayList<>();
        if (verdict == null) {
            problems.add("Choose your verdict: Strong hire, Weak hire or Do not hire.");
        }
        if (cleanNotes != null && cleanNotes.length() > RoundFeedback.MAX_LENGTH) {
            problems.add("Keep the notes to " + RoundFeedback.MAX_LENGTH + " characters.");
        }
        if (cleanTranscript != null && cleanTranscript.length() > RoundFeedback.MAX_TRANSCRIPT) {
            problems.add("Keep the transcript to " + RoundFeedback.MAX_TRANSCRIPT + " characters (paste the main part).");
        }
        if (!problems.isEmpty()) {
            throw new InvalidInputException(problems);
        }
        RoundFeedback saved = feedback.addFromInterviewer(candidate.id(), round, interviewer.id(), verdict, cleanNotes,
                cleanTranscript);
        if (saved.summaryStatus() == RoundFeedback.SummaryStatus.SUMMARIZING) {
            summarize.summarizeInBackground(saved.id());
        }
        alerts.verdictIn(candidate, round, interviewer, verdict);
        return saved;
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
