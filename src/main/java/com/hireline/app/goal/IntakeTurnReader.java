package com.hireline.app.goal;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.app.llm.LenientJson;
import com.hireline.app.llm.StructuredLlmCall.OutputReader;
import com.hireline.core.goal.Intake;

/**
 * One turn of the intake chat: the AI's next question to the hiring manager, or empty when it has what it needs.
 * Checked by code with the questions already asked: short, not asked before, no instruction-like text.
 */
class IntakeTurnReader implements OutputReader<Optional<Intake.Question>> {

    private final List<Intake.Question> before;

    IntakeTurnReader(List<Intake.Question> before) {
        this.before = List.copyOf(before);
    }

    @Override
    public Optional<Intake.Question> read(JsonNode output) {
        LenientJson turn = LenientJson.of(output);
        JsonNode done = turn.get("done", "finished");
        String question = strip(turn.text("question", "next_question", "text"));
        if (done != null && done.asBoolean(false) || question == null && done != null) {
            return Optional.empty();
        }
        if (question == null || question.isEmpty()) {
            throw new InvalidLlmOutputException("missing 'question' (or 'done': true)");
        }
        Intake.Question next = new Intake.Question(question, strip(turn.text("why", "reason")), null);
        List<Intake.Question> all = new ArrayList<>(before);
        all.add(next);
        List<String> problems = Intake.questionProblems(all);
        if (!problems.isEmpty()) {
            throw new InvalidLlmOutputException(String.join(" ", problems));
        }
        return Optional.of(next);
    }

    private static String strip(String text) {
        return text == null ? null : text.strip();
    }
}
