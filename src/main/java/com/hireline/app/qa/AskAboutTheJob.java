package com.hireline.app.qa;

import java.util.List;
import java.util.Optional;

import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.CandidateQuestion;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.interview.CandidateInput;
import com.hireline.core.port.CandidateQuestionRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;

/**
 * The candidate's Q&A page (step 11), reached by the private link in their emails (the same token as their
 * "delete my data" link). One question at a time, at most {@link CandidateQuestion#MAX_QUESTIONS}; a question that
 * reads like an instruction to an AI is refused before any AI call, with the interview's own check.
 */
@Service
public class AskAboutTheJob {

    public record Page(Candidate candidate, HiringGoal goal, List<CandidateQuestion> questions) {

        public boolean answering() {
            return questions.stream().anyMatch(q -> q.status() == CandidateQuestion.Status.ANSWERING);
        }

        public int left() {
            return Math.max(0, CandidateQuestion.MAX_QUESTIONS - questions.size());
        }
    }

    /** A row of the recruiter's Questions page: the question with who asked it, for which role. */
    public record Row(CandidateQuestion question, Candidate candidate, String role) {
    }

    /** The Questions page's tabs, each one status. */
    public enum Tab {
        TO_REPLY(CandidateQuestion.Status.FOR_RECRUITER), REPLIED(CandidateQuestion.Status.RECRUITER_REPLIED),
        AI(CandidateQuestion.Status.ANSWERED);

        public final CandidateQuestion.Status status;

        Tab(CandidateQuestion.Status status) {
            this.status = status;
        }

        public String label() {
            return switch (this) {
                case TO_REPLY -> "To reply";
                case REPLIED -> "Replied";
                case AI -> "Answered by AI";
            };
        }

        /** "to-reply", "replied", "ai" in links. */
        public String key() {
            return name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
        }

        public static Tab of(String param) {
            for (Tab tab : values()) {
                if (tab.key().equals(param)) {
                    return tab;
                }
            }
            return TO_REPLY;
        }
    }

    /** "From: Team, Interview process" under an answer. */
    public static String sourcesLine(CandidateQuestion question) {
        return question.sources().stream().map(AskAboutTheJob::label).collect(java.util.stream.Collectors.joining(", "));
    }

    private static String label(String id) {
        return switch (id) {
            case "company" -> "Company";
            case "department" -> "Sales department";
            case "team" -> "Team";
            case "job" -> "Job description";
            case "process" -> "Interview process";
            default -> id;
        };
    }

    private final CandidateRepository candidates;
    private final GoalRepository goals;
    private final CandidateQuestionRepository questions;
    private final AnswerQuestion answerer;

    public AskAboutTheJob(CandidateRepository candidates, GoalRepository goals, CandidateQuestionRepository questions,
                          AnswerQuestion answerer) {
        this.candidates = candidates;
        this.goals = goals;
        this.questions = questions;
        this.answerer = answerer;
    }

    public Optional<Page> page(String token) {
        return candidates.findByAccessToken(token).map(candidate -> new Page(candidate,
                goals.find(candidate.goalId()).orElseThrow(), questions.findByCandidate(candidate.id())));
    }

    /** Saves the question and answers it in the background. The token must be a candidate's (see {@link #page}). */
    public CandidateQuestion ask(String token, String text) {
        Page page = page(token).orElseThrow(() -> new IllegalArgumentException("Unknown link"));
        String question = CandidateInput.clean(text == null ? "" : text).strip();
        if (question.isEmpty()) {
            throw new InvalidInputException("Type your question first.");
        }
        if (question.length() > CandidateQuestion.MAX_LENGTH) {
            throw new InvalidInputException("Your question is " + question.length() + " characters; please keep it under "
                    + CandidateQuestion.MAX_LENGTH + ".");
        }
        if (CandidateInput.manipulationPhrase(question).isPresent()) {
            throw new InvalidInputException("Please ask about the job, the company, the team or the interview process.");
        }
        if (page.answering()) {
            throw new InvalidInputException("Your last question is still being answered. Ask the next one in a moment.");
        }
        if (page.left() == 0) {
            throw new InvalidInputException("You have asked " + CandidateQuestion.MAX_QUESTIONS
                    + " questions. For anything else, reply to one of our emails and the recruiter will answer.");
        }
        CandidateQuestion saved = questions.add(page.candidate().id(), question).orElseThrow(() ->
                new InvalidInputException("Your last question is still being answered. Ask the next one in a moment."));
        answerer.answerInBackground(saved.id());
        return saved;
    }

    /** The recruiter replied to a passed-on question by email. */
    public boolean markReplied(long candidateId, long questionId) {
        return questions.recruiterReplied(candidateId, questionId, null);
    }

    /** Every candidate's questions on one tab, newest first. */
    public List<Row> rows(Tab tab) {
        java.util.Map<Long, Candidate> who = new java.util.HashMap<>();
        java.util.Map<Long, String> roles = new java.util.HashMap<>();
        return questions.findByStatus(tab.status).stream().flatMap(q -> who
                .computeIfAbsent(q.candidateId(), id -> candidates.find(id).orElse(null)) instanceof Candidate c
                ? java.util.stream.Stream.of(new Row(q, c, roles.computeIfAbsent(c.goalId(),
                        g -> goals.find(g).map(HiringGoal::role).orElse("-"))))
                : java.util.stream.Stream.empty()).toList();
    }

    public java.util.Map<Tab, Integer> counts() {
        var byStatus = questions.countByStatus();
        var counts = new java.util.EnumMap<Tab, Integer>(Tab.class);
        for (Tab tab : Tab.values()) {
            counts.put(tab, byStatus.getOrDefault(tab.status, 0));
        }
        return counts;
    }

    public List<CandidateQuestion> forCandidate(long candidateId) {
        return questions.findByCandidate(candidateId);
    }

    /** A restart while the AI was answering: answer again (a separate call through the proxy keeps it @Async). */
    @EventListener(ApplicationReadyEvent.class)
    void afterRestart() {
        questions.findAnswering().forEach(q -> answerer.answerInBackground(q.id()));
    }
}
