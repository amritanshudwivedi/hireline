package com.hireline.core.goal;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.hireline.core.interview.CandidateInput;

/**
 * The intake chat: the AI's questions to the hiring manager before it drafts the role profile, one at a time,
 * and the manager's answers. Saved on the goal, then copied onto each profile version drafted from it, so a
 * version shows what the AI was told. While the goal waits for an answer, the last question has none; once the
 * chat is over, a question with no answer was skipped, and the draft lists an assumption for it.
 *
 * @param promptVersion the prompt that wrote the latest question; model, the model that did
 */
public record Intake(List<Question> questions, String promptVersion, String model) {

    public static final int MAX_QUESTIONS = 5;
    public static final int MAX_QUESTION = 200;
    public static final int MAX_WHY = 200;
    public static final int MAX_ANSWER = 500;

    public Intake {
        questions = questions == null ? List.of() : List.copyOf(questions);
    }

    /** @param answer null until answered; null after the answers are in means skipped */
    public record Question(String question, String why, String answer) {

        public boolean answered() {
            return answer != null && !answer.isBlank();
        }
    }

    public boolean answered() {
        return questions.stream().anyMatch(Question::answered);
    }

    /** No more questions: code's cap, whatever the AI would still ask. */
    public boolean full() {
        return questions.size() >= MAX_QUESTIONS;
    }

    /** The chat with the AI's next question added (not answered yet). */
    public Intake ask(Question next, String promptVersion, String model) {
        List<Question> result = new ArrayList<>(questions);
        result.add(new Question(next.question(), next.why(), null));
        return new Intake(result, promptVersion, model);
    }

    /** The chat with this answer to the last question (blank or null → skipped), cleaned; check answerProblems. */
    public Intake answerLast(String answer) {
        if (questions.isEmpty()) {
            throw new IllegalStateException("No question to answer");
        }
        String cleaned = answer == null ? "" : CandidateInput.clean(answer).strip();
        List<Question> result = new ArrayList<>(questions);
        Question last = result.removeLast();
        result.add(new Question(last.question(), last.why(), cleaned.isEmpty() ? null : cleaned));
        return new Intake(result, promptVersion, model);
    }

    /** Problems with the answers; empty means they can be sent to the AI (as data). */
    public List<String> answerProblems() {
        List<String> problems = new ArrayList<>();
        for (Question q : questions) {
            if (!q.answered()) {
                continue;
            }
            if (q.answer().length() > MAX_ANSWER) {
                problems.add("Keep each answer to " + MAX_ANSWER + " characters (\"" + q.question() + "\").");
            }
            CandidateInput.manipulationPhrase(q.answer()).ifPresent(found -> problems.add(
                    "An answer reads like an instruction to the AI (\"" + found + "\"). Answer the question only."));
        }
        return problems;
    }

    /** Problems with the AI's questions; empty means they can be shown. */
    public static List<String> questionProblems(List<Question> questions) {
        List<String> problems = new ArrayList<>();
        if (questions.size() > MAX_QUESTIONS) {
            problems.add("At most " + MAX_QUESTIONS + " questions, got " + questions.size() + ".");
        }
        List<String> seen = new ArrayList<>();
        for (Question q : questions) {
            if (q.question() == null || q.question().isBlank()) {
                problems.add("A question is empty.");
                continue;
            }
            if (q.question().length() > MAX_QUESTION) {
                problems.add("A question is over " + MAX_QUESTION + " characters.");
            }
            if (q.why() != null && q.why().length() > MAX_WHY) {
                problems.add("A \"why\" is over " + MAX_WHY + " characters.");
            }
            String key = q.question().strip().toLowerCase(Locale.ROOT);
            if (seen.contains(key)) {
                problems.add("The same question twice: " + q.question());
            }
            seen.add(key);
            Optional<String> phrase = CandidateInput.manipulationPhrase(q.question())
                    .or(() -> q.why() == null ? Optional.empty() : CandidateInput.manipulationPhrase(q.why()));
            phrase.ifPresent(found -> problems.add("A question reads like an instruction (\"" + found + "\")."));
        }
        return problems;
    }
}
