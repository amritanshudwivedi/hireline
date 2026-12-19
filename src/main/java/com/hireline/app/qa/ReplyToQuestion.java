package com.hireline.app.qa;

import com.hireline.app.email.QueueEmail;
import com.hireline.app.InvalidInputException;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.CandidateQuestion;
import com.hireline.core.email.EmailKind;
import com.hireline.core.port.CandidateQuestionRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * The recruiter answers a question the AI passed on, in the app: the reply is saved on the question (the candidate
 * sees it on their Q&A page) and emailed to them (RECRUITER_REPLY, a template we wrote with the recruiter's words in
 * it; never the AI's), in one transaction. Only while the question waits for the recruiter: a second send, or one from
 * another tab, finds it replied and changes nothing.
 */
@Service
public class ReplyToQuestion {

    private final CandidateQuestionRepository questions;
    private final CandidateRepository candidates;
    private final GoalRepository goals;
    private final QueueEmail queueEmail;
    private final String publicBaseUrl;

    ReplyToQuestion(CandidateQuestionRepository questions, CandidateRepository candidates, GoalRepository goals,
                    QueueEmail queueEmail, @Value("${hireline.public-base-url}") String publicBaseUrl) {
        this.questions = questions;
        this.candidates = candidates;
        this.goals = goals;
        this.queueEmail = queueEmail;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    }

    @Transactional
    public void reply(long candidateId, long questionId, String text) {
        String reply = text == null ? "" : text.replace("\r\n", "\n").strip();
        if (reply.isEmpty()) {
            throw new InvalidInputException(List.of("Write your reply first."));
        }
        if (reply.length() > CandidateQuestion.MAX_RECRUITER_REPLY) {
            throw new InvalidInputException(List.of("Keep the reply under " + CandidateQuestion.MAX_RECRUITER_REPLY
                    + " characters (it is " + reply.length() + ")."));
        }
        CandidateQuestion question = questions.find(questionId).filter(q -> q.candidateId() == candidateId)
                .orElseThrow(() -> new InvalidInputException(List.of("That question was not found.")));
        if (!questions.recruiterReplied(candidateId, questionId, reply)) {
            throw new InvalidInputException(List.of("Not sent: this question was already replied to (perhaps from "
                    + "another tab, or marked replied by email)."));
        }
        Candidate candidate = candidates.find(candidateId).orElseThrow();
        // No email address (an uploaded CV without one): the reply is still on their Q&A page, and the pages say so.
        queueEmail.queue(candidateId, candidate.email(), EmailKind.RECRUITER_REPLY, null, Map.of(
                "name", candidate.name(),
                "role", goals.find(candidate.goalId()).map(g -> g.role()).orElse("this"),
                "question", question.question(),
                "answer", reply,
                "deleteLink", publicBaseUrl + "/privacy/" + candidate.accessToken()), Duration.ZERO);
    }
}
