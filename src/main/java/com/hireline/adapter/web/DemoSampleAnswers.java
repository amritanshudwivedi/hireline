package com.hireline.adapter.web;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.core.interview.CandidateInput;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.interview.InterviewStage;
import com.hireline.core.interview.TranscriptTurn;

/**
 * Demo profile only: ready answers for the AI interview page (classpath demo/sample-answers.json), so a walkthrough
 * need not type a whole role-play. They only fill the answer box; the candidate still presses Send, so the AI's
 * reply and the scoring stay real. The file is checked at startup: every part has a good, OK and bad answer, each
 * within the message limit and never tripping the manipulation check, so a sample cannot get a candidate flagged.
 */
@Component
@Profile("demo")
class DemoSampleAnswers {

    static final String FILE = "demo/sample-answers.json";

    enum Level { GOOD, OK, BAD }

    private final List<Pattern> specWords = new ArrayList<>();
    private final Map<InterviewStage, Map<Level, String>> answers = new EnumMap<>(InterviewStage.class);

    @Autowired
    DemoSampleAnswers(ObjectMapper json) {
        this(read(json));
    }

    DemoSampleAnswers(JsonNode file) {
        file.path("spec_words").forEach(word -> specWords.add(
                Pattern.compile("\\b" + Pattern.quote(word.asText().toLowerCase(Locale.ROOT)) + "\\b")));
        if (specWords.isEmpty()) {
            throw new IllegalStateException(FILE + ": spec_words is empty");
        }
        for (InterviewStage part : InterviewStage.values()) {
            Map<Level, String> byLevel = new EnumMap<>(Level.class);
            for (Level level : Level.values()) {
                String text = file.path("answers").path(part.name()).path(level.name()).asText("");
                if (text.isBlank() || text.length() > CandidateInput.MAX_LENGTH) {
                    throw new IllegalStateException(FILE + ": " + part + "/" + level + " is missing or too long");
                }
                CandidateInput.manipulationPhrase(text).ifPresent(phrase -> {
                    throw new IllegalStateException(FILE + ": " + part + "/" + level + " trips the manipulation check (\""
                            + phrase + "\")");
                });
                byLevel.put(level, text);
            }
            answers.put(part, byLevel);
        }
    }

    /** A sales role-play: its title, scenario or candidate brief uses one of the file's words as a whole word. */
    boolean fits(InterviewSpec spec) {
        String text = Stream.of(spec.title(), spec.scenario(), spec.candidateBrief())
                .map(s -> s == null ? "" : s.toLowerCase(Locale.ROOT))
                .reduce("", (a, b) -> a + "\n" + b);
        return specWords.stream().anyMatch(word -> word.matcher(text).find());
    }

    /** The answer for the part the candidate is answering now: the part of the AI's latest line. */
    Optional<String> answer(Interview interview, String level) {
        Level chosen;
        try {
            chosen = Level.valueOf(level.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        InterviewStage part = InterviewStage.OPENING;
        for (TranscriptTurn turn : interview.transcript()) {
            if (turn.speaker() == TranscriptTurn.Speaker.BUYER && turn.stage() != null) {
                part = turn.stage();
            }
        }
        return Optional.of(answers.get(part).get(chosen));
    }

    private static JsonNode read(ObjectMapper json) {
        try (InputStream in = new ClassPathResource(FILE).getInputStream()) {
            return json.readTree(in);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + FILE, e);
        }
    }
}
