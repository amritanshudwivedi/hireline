package com.hireline.app.goal;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.app.llm.LenientJson;
import com.hireline.app.llm.StructuredLlmCall.OutputReader;
import com.hireline.core.goal.Intake;

/** The AI's questions to the hiring manager, checked by code: 0 to 5, short, no duplicates, no instructions. */
class IntakeQuestionsReader implements OutputReader<List<Intake.Question>> {

    @Override
    public List<Intake.Question> read(JsonNode output) {
        JsonNode list = LenientJson.of(output).get("questions", "clarifying_questions");
        if (list == null || !list.isArray()) {
            throw new InvalidLlmOutputException("missing 'questions' list");
        }
        List<Intake.Question> questions = new ArrayList<>();
        for (JsonNode item : list) {
            if (item.isTextual()) { // a plain list of questions is a small slip: no "why"
                questions.add(new Intake.Question(item.asText().strip(), null, null));
                continue;
            }
            LenientJson q = LenientJson.of(item);
            String why = q.text("why", "reason");
            questions.add(new Intake.Question(strip(q.text("question", "text")), strip(why), null));
        }
        List<String> problems = Intake.questionProblems(questions);
        if (!problems.isEmpty()) {
            throw new InvalidLlmOutputException(String.join(" ", problems));
        }
        return questions;
    }

    private static String strip(String text) {
        return text == null ? null : text.strip();
    }
}
