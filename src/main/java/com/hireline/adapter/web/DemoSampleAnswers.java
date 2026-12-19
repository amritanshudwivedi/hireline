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
import com.hireline.app.demo.CandidateSimulator;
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
    // The candidate simulator (app/demo) writes AI replies to the exact line asked; the file is the fallback.

    static final String FILE = "demo/sample-answers.json";

    enum Level { GOOD, OK, BAD }

    /** A sample for the box, and whether the candidate simulator wrote it (else it is the file's fixed one). */
    record Sample(String text, boolean aiWritten) {
    }

    /** Null in unit tests that check only the file. */
    private final CandidateSimulator simulator;
    private final List<Pattern> specWords = new ArrayList<>();
    private final Map<InterviewStage, Map<Level, String>> answers = new EnumMap<>(InterviewStage.class);

    @Autowired
    DemoSampleAnswers(ObjectMapper json, CandidateSimulator simulator) {
        this(read(json), simulator);
    }

    DemoSampleAnswers(ObjectMapper json) {
        this(read(json), null);
    }

    DemoSampleAnswers(JsonNode file, CandidateSimulator simulator) {
        this.simulator = simulator;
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

    /** Starts writing AI samples for the latest AI line, in the background (no-op when there is nothing new). */
    void prepare(Interview interview, InterviewSpec spec) {
        if (simulator != null) {
            simulator.prepare(interview, spec.candidateBrief());
        }
    }

    /**
     * The simulator's reply to the AI's latest line when it is ready, else the file's fixed answer for the part
     * of the call the AI is on.
     */
    Optional<Sample> answer(Interview interview, String level) {
        Level chosen;
        try {
            chosen = Level.valueOf(level.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        Optional<CandidateSimulator.Samples> written = simulator == null ? Optional.empty() : simulator.ready(interview);
        if (written.isPresent()) {
            CandidateSimulator.Samples samples = written.get();
            return Optional.of(new Sample(switch (chosen) {
                case GOOD -> samples.good();
                case OK -> samples.ok();
                case BAD -> samples.bad();
            }, true));
        }
        InterviewStage part = InterviewStage.OPENING;
        for (TranscriptTurn turn : interview.transcript()) {
            if (turn.speaker() == TranscriptTurn.Speaker.BUYER && turn.stage() != null) {
                part = turn.stage();
            }
        }
        return Optional.of(new Sample(answers.get(part).get(chosen), false));
    }

    private static JsonNode read(ObjectMapper json) {
        try (InputStream in = new ClassPathResource(FILE).getInputStream()) {
            return json.readTree(in);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + FILE, e);
        }
    }
}
