package com.hireline.app.demo;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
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
 * a bad reply to that exact line, in the background on its own thread (design rule 5), so a click on a sample
 * link is instant.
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

    /** The AI line a set is for (the transcript size right after it), and how far it got. */
    private record Entry(int turns, State state, Samples samples, Instant failedAt) {
        enum State { WRITING, READY, FAILED }
    }

    /** A failed line is tried again on a later page view, but not more often than this. */
    static final Duration RETRY_AFTER = Duration.ofSeconds(30);

    private final PromptLibrary prompts;
    private final StructuredLlmCall llm;
    private final ObjectMapper json;
    private final boolean fakeAi;
    private final Executor executor;
    private final Map<Long, Entry> latest = new ConcurrentHashMap<>();

    @Autowired
    public CandidateSimulator(PromptLibrary prompts, StructuredLlmCall llm, ObjectMapper json,
                              @Value("${hireline.llm.provider}") String provider) {
        this(prompts, llm, json, provider, ownExecutor());
    }

    CandidateSimulator(PromptLibrary prompts, StructuredLlmCall llm, ObjectMapper json, String provider,
                       Executor executor) {
        this.prompts = prompts;
        this.llm = llm;
        this.json = json;
        this.fakeAi = "fake".equalsIgnoreCase(provider);
        this.executor = executor;
    }

    /**
     * Its own thread, not Spring's shared pool, so a slow or down provider never holds up the buyer's replies,
     * scoring or screening. A short queue that drops the oldest task: a newer line makes older ones stale.
     */
    private static Executor ownExecutor() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(4),
                runnable -> {
                    Thread thread = new Thread(runnable, "candidate-simulator");
                    thread.setDaemon(true);
                    return thread;
                }, new ThreadPoolExecutor.DiscardOldestPolicy());
        return pool;
    }

    @PreDestroy
    void stop() {
        if (executor instanceof ThreadPoolExecutor pool) {
            pool.shutdownNow();
        }
    }

    /** The replies to the interview's latest AI line, once written. */
    public Optional<Samples> ready(Interview interview) {
        Entry entry = latest.get(interview.id());
        return entry != null && entry.turns() == interview.transcript().size() && entry.state() == Entry.State.READY
                ? Optional.of(entry.samples()) : Optional.empty();
    }

    /**
     * Starts writing the replies to the latest AI line in the background (design rule 5), unless they are written,
     * under way, or failed less than {@link #RETRY_AFTER} ago. Called on every page view, so it returns at once.
     */
    public void prepare(Interview interview, String candidateBrief) {
        List<TranscriptTurn> transcript = interview.transcript();
        if (fakeAi || interview.awaitingBuyer() || transcript.isEmpty()
                || transcript.getLast().speaker() != TranscriptTurn.Speaker.BUYER) {
            return;
        }
        int turns = transcript.size();
        Entry before = latest.get(interview.id());
        if (before != null && (before.turns() > turns || before.turns() == turns && !retryable(before))) {
            return;
        }
        Entry mine = new Entry(turns, Entry.State.WRITING, null, null);
        boolean claimed = before == null ? latest.putIfAbsent(interview.id(), mine) == null
                : latest.replace(interview.id(), before, mine);
        if (claimed) { // else another page view got there first
            executor.execute(() -> write(interview.id(), mine, transcript, candidateBrief));
        }
    }

    /** Tests: makes the interview's failure look older. */
    void backdateFailure(long interviewId, Duration by) {
        latest.computeIfPresent(interviewId, (id, entry) -> entry.state() == Entry.State.FAILED
                ? new Entry(entry.turns(), entry.state(), null, entry.failedAt().minus(by)) : entry);
    }

    private static boolean retryable(Entry entry) {
        return entry.state() == Entry.State.FAILED && entry.failedAt().plus(RETRY_AFTER).isBefore(Instant.now());
    }

    private void write(long interviewId, Entry mine, List<TranscriptTurn> transcript, String candidateBrief) {
        if (latest.get(interviewId) != mine) {
            return; // a newer line came while this waited: not worth paying for
        }
        Entry done;
        try {
            done = new Entry(mine.turns(), Entry.State.READY, write(transcript, candidateBrief), null);
        } catch (RuntimeException e) {
            log.warn("Interview {}: sample answers not written, the page uses the fixed ones: {}",
                    interviewId, e.getMessage());
            done = new Entry(mine.turns(), Entry.State.FAILED, null, Instant.now());
        }
        latest.replace(interviewId, mine, done);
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

    private record Line(String speaker, String text) {
    }

    private String input(List<TranscriptTurn> transcript) {
        Map<String, Object> input = new LinkedHashMap<>();
        // A record, not Map.of: a fixed field order keeps the input, and so the cache key, the same on every run.
        input.put("transcript", transcript.stream()
                .map(turn -> new Line(turn.speaker() == TranscriptTurn.Speaker.BUYER ? "customer" : "candidate",
                        turn.text()))
                .toList());
        try {
            return json.writeValueAsString(input);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
