package com.hireline.app.interview;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.hireline.app.InvalidInputException;
import com.hireline.app.candidate.MoveStage;
import com.hireline.app.email.QueueEmail;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.Stage;
import com.hireline.core.email.EmailKind;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.InterviewStatus;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.RoleProfileRepository;

/**
 * The recruiter invites a candidate to the AI role-play: a private link (128 random bits) and an invite
 * email, saved together. A SCREENED candidate moves to ROUND_1 (the AI interview) in the same transaction;
 * a candidate already in ROUND_1 can be invited again. No other stage can be invited.
 */
@Service
@EnableConfigurationProperties(InterviewSettings.class)
public class InviteToInterview {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM yyyy");

    private final CandidateRepository candidates;
    private final GoalRepository goals;
    private final InterviewRepository interviews;
    private final QueueEmail queueEmail;
    private final InterviewSettings settings;
    private final TransactionTemplate tx;
    private final String publicBaseUrl;
    private final MoveStage moveStage;
    private final RoleProfileRepository profiles;
    private final InterviewSpecs specs;

    public InviteToInterview(CandidateRepository candidates, GoalRepository goals, InterviewRepository interviews,
                             QueueEmail queueEmail, InterviewSettings settings, TransactionTemplate tx,
                             @Value("${hireline.public-base-url}") String publicBaseUrl, MoveStage moveStage,
                             RoleProfileRepository profiles, InterviewSpecs specs) {
        this.moveStage = moveStage;
        this.profiles = profiles;
        this.specs = specs;
        this.candidates = candidates;
        this.goals = goals;
        this.interviews = interviews;
        this.queueEmail = queueEmail;
        this.settings = settings;
        this.tx = tx;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    }

    /** An open interview is returned as it is: one link per candidate at a time. */
    public Interview invite(long candidateId) {
        Candidate candidate = candidates.find(candidateId)
                .orElseThrow(() -> new InvalidInputException("No candidate " + candidateId));
        if (candidate.stage() != Stage.SCREENED && candidate.stage() != Stage.ROUND_1) {
            throw new InvalidInputException("Only a screened candidate, or one already in round 1, can be invited.");
        }
        Optional<Interview> open = interviews.findByCandidate(candidateId).stream()
                .filter(i -> i.status() == InterviewStatus.PENDING || i.status() == InterviewStatus.IN_PROGRESS)
                .findFirst();
        if (open.isPresent()) {
            return open.get();
        }
        String role = goals.find(candidate.goalId()).map(goal -> goal.role()).orElse("this");
        return tx.execute(status -> {
            if (candidate.stage() == Stage.SCREENED) {
                moveStage.enterAiInterview(candidateId);
            }
            Interview created = interviews.create(candidateId, newToken(), specVersion(candidateId),
                    settings.linkValidFor());
            queueEmail.queue(candidateId, candidate.email(), EmailKind.INTERVIEW_INVITE, Stage.ROUND_1, Map.of(
                    "name", candidate.name(),
                    "role", role,
                    "expires", DAY.format(created.expiresAt().atZone(ZoneId.systemDefault())),
                    "interviewLink", link(created),
                    "deleteLink", publicBaseUrl + "/privacy/" + candidate.accessToken()), Duration.ZERO);
            return created;
        });
    }

    /**
     * The spec of the profile version the candidate's round plan is pinned to (entering round 1 pins it):
     * that version's own spec, or the default for versions from before step 5c.
     */
    private String specVersion(long candidateId) {
        Candidate pinned = candidates.find(candidateId).orElseThrow();
        if (pinned.roundPlanVersion() == null) {
            return specs.defaultSpec().version();
        }
        return profiles.find(pinned.goalId(), pinned.roundPlanVersion())
                .map(specs::versionFor)
                .orElseGet(() -> specs.defaultSpec().version());
    }

    public String link(Interview interview) {
        return publicBaseUrl + "/interview/" + interview.token();
    }

    private static String newToken() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
