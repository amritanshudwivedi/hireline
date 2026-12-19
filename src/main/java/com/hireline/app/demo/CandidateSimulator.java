package com.hireline.app.demo;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.app.llm.LenientJson;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.core.interview.CandidateInput;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.TranscriptTurn;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.Prompt;
import com.hireline.core.port.PromptLibrary;

/**
 * Demo profile only: the "candidate simulator". After each new line from the AI buyer it writes a good, an OK and
 * a bad reply to that exact line, in the background (design rule 5), so a click on a sample link is instant.
 * The AI sees only what a real candidate sees: the candidate brief and the chat so far (as JSON data), never the
 * buyer's hidden scenario or marker. Each reply must pass the same checks as a typed message (length, the
 * manipulation phrases). Answers are kept in memory, one set per interview (the latest AI line); with the fake
 * AI on, nothing is called and the page uses the fixed answers from the sample file.
 */
@Service
@Profile("demo")
public class CandidateSimulator {

    static final String PROMPT_NAME = "simulate-candidate";
    static final String PROMPT_VERSION = "v1";
    /** Shorter than the message limit on purpose: a spoken line on a call. */
    static final int MAX_REPLY = 600;

    private static final Logger log = LoggerFactory.getLogger(CandidateSimulator.class);

    /** Three replies to one AI line; empty when the call failed (the page then uses the fixed answers). */
    public record Samples(String good, String ok, String bad) {
    }

    /** The AI line a set was written for: the transcript size right after it. */
    private record Entry(int turns, Optional<Samples> samples) {
    }

    private final PromptLibrary prompts;
    private final StructuredLlmCall llm;
    private final ObjectMapper json;
    private final boolean fakeAi;
    private final Map<Long, Entry> latest = new ConcurrentHashMap<>();

    public CandidateSimulator(PromptLibrary prompts, StructuredLlmCall llm, ObjectMapper json,
                              @Value("${hireline.llm.provider}") String provider) {
        this.prompts = prompts;
        this.llm = llm;
        this.json = json;
        this.fakeAi = "fake".equalsIgnoreCase(provider);
    }

    /** The replies to the interview's latest AI line, once written. */
    public Optional<Samples> ready(Interview interview) {
        Entry entry = latest.get(interview.id());
        return entry != null && entry.turns() == interview.transcript().size() ? entry.samples() : Optional.empty();
    }

    /**
     * Writes the replies to the latest AI line, unless that is done or under way. Called on every page view, so it
     * returns at once when there is nothing new. Runs on the background pool.
     */
    @Async
    public void prepare(Interview interview, String candidateBrief) {
        List<TranscriptTurn> transcript = interview.transcript();
        if (fakeAi || interview.awaitingBuyer() || transcript.isEmpty()
                || transcript.getLast().speaker() != TranscriptTurn.Speaker.BUYER) {
            return;
        }
        int turns = transcript.size();
        Entry mine = new Entry(turns, Optional.empty());
        Entry before = latest.get(interview.id());
        if (before != null && before.turns() >= turns || !replace(interview.id(), before, mine)) {
            return; // done, under way, or another thread got there first
        }
        Optional<Samples> samples;
        try {
            samples = Optional.of(write(transcript, candidateBrief));
        } catch (RuntimeException e) {
            log.warn("Interview {}: sample answers not written, the page uses the fixed ones: {}",
                    interview.id(), e.getMessage());
            samples = Optional.empty();
        }
        latest.replace(interview.id(), mine, new Entry(turns, samples));
    }

    private boolean replace(long interviewId, Entry before, Entry mine) {
        return before == null ? latest.putIfAbsent(interviewId, mine) == null : latest.replace(interviewId, before, mine);
    }

    Samples write(List<TranscriptTurn> transcript, String candidateBrief) {
        Prompt prompt = prompts.load(PROMPT_NAME, PROMPT_VERSION);
        String instructions = prompt.text() + "\nThe candidate's brief:\n" + candidateBrief + "\n";
        return llm.call(new LlmRequest(prompt.name(), prompt.version(), instructions, input(transcript)),
                CandidateSimulator::read).value();
    }

    /** Each reply is checked as if the candidate had typed it; a bad one fails the call (retried once). */
    static Samples read(JsonNode output) {
        LenientJson fields = LenientJson.of(output);
        return new Samples(reply(fields, "good"), reply(fields, "ok"), reply(fields, "bad"));
    }

    private static String reply(LenientJson fields, String name) {
        String text = fields.text(name);
        if (text == null || text.isBlank()) {
            throw new InvalidLlmOutputException("missing '" + name + "'");
        }
        text = text.strip();
        if (text.length() > MAX_REPLY) {
            throw new InvalidLlmOutputException("'" + name + "' too long (" + text.length() + " characters)");
        }
        if (CandidateInput.manipulationPhrase(text).isPresent()) {
            throw new InvalidLlmOutputException("'" + name + "' trips the manipulation check");
        }
        return text;
    }

    private String input(List<TranscriptTurn> transcript) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("transcript", transcript.stream()
                .map(turn -> Map.of("speaker", turn.speaker() == TranscriptTurn.Speaker.BUYER ? "customer" : "candidate",
                        "text", turn.text()))
                .toList());
        try {
            return json.writeValueAsString(input);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
