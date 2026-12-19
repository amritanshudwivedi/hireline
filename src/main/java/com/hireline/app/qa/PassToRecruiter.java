package com.hireline.app.qa;

import com.hireline.app.email.QueueEmail;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.email.EmailKind;
import com.hireline.core.port.CandidateQuestionRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Map;

/**
 * A question the AI does not answer goes to the recruiter: it waits on the candidate page, and an email
 * (RECRUITER_QUESTION, through the outbox like every other) tells the recruiter, in the same transaction, so there is
 * never one without the other. Only on the move out of ANSWERING: a question passed on twice sends one email.
 */
@Service
public class PassToRecruiter {

    private final CandidateQuestionRepository questions;
    private final CandidateRepository candidates;
    private final GoalRepository goals;
    private final QueueEmail queueEmail;
    private final String recruiterEmail;
    private final String publicBaseUrl;

    PassToRecruiter(CandidateQuestionRepository questions, CandidateRepository candidates, GoalRepository goals,
                    QueueEmail queueEmail, @Value("${hireline.recruiter-email}") String recruiterEmail,
                    @Value("${hireline.public-base-url}") String publicBaseUrl) {
        this.questions = questions;
        this.candidates = candidates;
        this.goals = goals;
        this.queueEmail = queueEmail;
        this.recruiterEmail = recruiterEmail;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    }

    @Transactional
    public void pass(long questionId, String reason, String promptVersion, String model) {
        if (!questions.forRecruiter(questionId, reason, promptVersion, model)) {
            return; // not being answered any more: someone else passed it on
        }
        var question = questions.find(questionId).orElseThrow();
        Candidate candidate = candidates.find(question.candidateId()).orElseThrow();
        queueEmail.queue(candidate.id(), recruiterEmail, EmailKind.RECRUITER_QUESTION, null, Map.of(
                "candidateName", candidate.name(),
                "candidateEmail", candidate.email() == null ? "(no email address)" : candidate.email(),
                "role", goals.find(candidate.goalId()).map(g -> g.role()).orElse("a role"),
                "question", question.question(),
                "reason", reason,
                "candidatePage", publicBaseUrl + "/candidates/" + candidate.id()), Duration.ZERO);
    }
}
