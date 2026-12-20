package com.hireline.app.candidate;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.hireline.app.InvalidInputException;
import com.hireline.app.email.QueueEmail;
import com.hireline.core.candidate.Actor;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.CandidateSource;
import com.hireline.core.candidate.StageEvent;
import com.hireline.core.email.EmailKind;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.FileStore;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.ResumeTextExtractor;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.port.StageEventRepository;
import com.hireline.core.port.UnreadableResumeException;

/**
 * A candidate applies on the public job page. Same pipeline as a recruiter upload
 * (Tika, then the AI reads and code scores in the background), plus a thank-you email.
 */
@Service
public class ApplyForJob {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Logger log = LoggerFactory.getLogger(ApplyForJob.class);

    public record Application(String name, String email, boolean consent, String fileName, byte[] content) {
    }

    private final GoalRepository goals;
    private final RoleProfileRepository profiles;
    private final CandidateRepository candidates;
    private final StageEventRepository stageEvents;
    private final ResumeTextExtractor textExtractor;
    private final FileStore fileStore;
    private final QueueEmail queueEmail;
    private final ScreenCandidate screener;
    private final TransactionTemplate tx;
    private final String publicBaseUrl;
    private final Duration thankYouDelay;

    public ApplyForJob(GoalRepository goals, RoleProfileRepository profiles, CandidateRepository candidates,
                       StageEventRepository stageEvents, ResumeTextExtractor textExtractor, FileStore fileStore,
                       QueueEmail queueEmail, ScreenCandidate screener, TransactionTemplate tx,
                       @Value("${hireline.public-base-url}") String publicBaseUrl,
                       @Value("${hireline.mail.thank-you-delay:0s}") Duration thankYouDelay) {
        this.goals = goals;
        this.profiles = profiles;
        this.candidates = candidates;
        this.stageEvents = stageEvents;
        this.textExtractor = textExtractor;
        this.fileStore = fileStore;
        this.queueEmail = queueEmail;
        this.screener = screener;
        this.tx = tx;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
        this.thankYouDelay = thankYouDelay;
    }

    /**
     * Open when the goal has an approved profile (nobody applies to a bar no recruiter has approved)
     * and the recruiter has applications open on this day.
     */
    public boolean isOpen(long goalId) {
        return profiles.findLatestApproved(goalId).isPresent()
                && goals.find(goalId).map(goal -> goal.applications().acceptingOn(LocalDate.now())).orElse(false);
    }

    public void apply(long goalId, Application application) {
        HiringGoal goal = goals.find(goalId).orElseThrow(() -> new InvalidInputException("No such job."));
        if (!isOpen(goalId)) {
            throw new InvalidInputException("This job is not accepting applications.");
        }
        String name = application.name() == null ? "" : application.name().strip();
        String email = application.email() == null ? "" : application.email().strip();
        check(name, email, application);

        // Same answer either way, so the form cannot be used to find out who already applied.
        if (candidates.existsByEmail(goalId, email)) {
            log.info("Goal {}: repeat application ignored", goalId);
            return;
        }
        String text;
        try {
            text = textExtractor.extract(application.content(), application.fileName());
        } catch (UnreadableResumeException e) {
            throw new InvalidInputException(e.getMessage());
        }
        String storedFile = fileStore.save(application.content(), application.fileName());
        Candidate candidate;
        try {
            candidate = tx.execute(status -> {
                Candidate created = candidates.create(goalId, name, email, storedFile, text, CandidateSource.APPLIED);
                stageEvents.record(StageEvent.entry(created.id(), Actor.CANDIDATE, "Applied via job page"));
                queueEmail.queue(created.id(), email, EmailKind.THANK_YOU, null, Map.of(
                        "name", name,
                        "role", goal.role(),
                        "deleteLink", publicBaseUrl + "/privacy/" + created.accessToken()), thankYouDelay);
                return created;
            });
        } catch (DuplicateKeyException e) {
            // The same form sent twice at once (a double click): the other request saved it. Same answer as a repeat,
            // and the exception is not logged, since its message holds the address (review, 20 Dec).
            fileStore.delete(storedFile);
            log.info("Goal {}: repeat application ignored (sent twice at once)", goalId);
            return;
        }
        screener.screenInBackground(candidate.id());
    }

    private static void check(String name, String email, Application application) {
        List<String> problems = new ArrayList<>();
        if (name.isEmpty() || name.length() > 200) {
            problems.add("Enter your name.");
        }
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) {
            problems.add("Enter a valid email address.");
        }
        if (application.content() == null || application.content().length == 0) {
            problems.add("Attach your resume.");
        }
        if (!application.consent()) {
            problems.add("Please agree to how we use your resume.");
        }
        if (!problems.isEmpty()) {
            throw new InvalidInputException(problems);
        }
    }
}
