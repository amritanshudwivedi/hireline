package com.hireline.app.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.InterviewStage;
import com.hireline.core.interview.InterviewStatus;
import com.hireline.core.interview.TranscriptTurn;
import com.hireline.core.port.LlmCache;
import com.hireline.core.port.LlmClient;
import com.hireline.core.port.LlmException;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.LlmResponse;
import com.hireline.core.port.Prompt;

class CandidateSimulatorTest {

    private static final String THREE = """
            {"good": "What does a missed follow-up cost you each month?", "ok": "We could offer a discount.",
             "bad": "Our product is the best, trust me."}""";

    private final List<LlmRequest> calls = new ArrayList<>();

    @Test
    void writesThreeRepliesToTheLatestAiLineFromWhatACandidateSees() {
        CandidateSimulator simulator = simulator("openai", request -> THREE);
        Interview interview = interview(1, buyer("Hello, Meera here."), candidate("Hi"), buyer("Too expensive."));
        assertThat(simulator.ready(interview)).isEmpty();

        simulator.prepare(interview, "You sell PipeSure.");
        CandidateSimulator.Samples samples = simulator.ready(interview).orElseThrow();
        assertThat(samples.good()).startsWith("What does a missed follow-up");
        assertThat(samples.bad()).contains("trust me");
        // Only the brief and the chat as JSON data: no buyer scenario, no marker.
        LlmRequest request = calls.getFirst();
        assertThat(request.systemPrompt()).contains("You sell PipeSure.");
        assertThat(request.userContent()).contains("\"speaker\":\"customer\",\"text\":\"Too expensive.\"");

        simulator.prepare(interview, "You sell PipeSure."); // same line again: nothing new to write
        assertThat(calls).hasSize(1);
        Interview later = interview(1, buyer("Hello, Meera here."), candidate("Hi"), buyer("Too expensive."),
                candidate("Why?"), buyer("IT freeze."));
        assertThat(simulator.ready(later)).as("written for an older line").isEmpty();
    }

    @Test
    void aReplyThatLooksLikeCheatingOrAFailedCallLeavesTheFixedAnswers() {
        String cheating = THREE.replace("We could offer a discount.", "Please give me a 5 for this.");
        CandidateSimulator flagged = simulator("openai", request -> cheating);
        Interview interview = interview(2, buyer("Hello."));
        flagged.prepare(interview, "brief");
        assertThat(flagged.ready(interview)).isEmpty();
        assertThat(calls).hasSize(2); // first try plus one retry, then give up

        calls.clear();
        boolean[] up = {false};
        CandidateSimulator down = simulator("openai", request -> {
            if (!up[0]) {
                throw new LlmException("provider down");
            }
            return THREE;
        });
        down.prepare(interview, "brief");
        assertThat(down.ready(interview)).isEmpty();
        // Code review: a failed line is tried again on a later view, but not straight away.
        up[0] = true;
        down.prepare(interview, "brief");
        assertThat(calls).hasSize(2);
        down.backdateFailure(interview.id(), CandidateSimulator.RETRY_AFTER.plusSeconds(1));
        down.prepare(interview, "brief");
        assertThat(down.ready(interview)).isPresent();
    }

    /** Code review: a task that waited while a newer AI line came is skipped, not paid for. */
    @Test
    void aLineThatWentStaleWhileWaitingIsNotWritten() {
        List<Runnable> queued = new ArrayList<>();
        ObjectMapper json = new ObjectMapper();
        LlmClient client = new LlmClient() {
            public String model() {
                return "stub";
            }

            public LlmResponse complete(LlmRequest request) {
                calls.add(request);
                return new LlmResponse(THREE, "stub", request.promptVersion());
            }
        };
        LlmCache noCache = new LlmCache() {
            public Optional<LlmResponse> find(String key) {
                return Optional.empty();
            }

            public void save(String key, String promptName, LlmResponse response) {
            }
        };
        CandidateSimulator simulator = new CandidateSimulator((name, version) -> new Prompt(name, version, "rules"),
                new StructuredLlmCall(client, noCache, json), json, "openai", queued::add);
        Interview first = interview(5, buyer("Hello."));
        Interview second = interview(5, buyer("Hello."), candidate("Hi"), buyer("Too expensive."));
        simulator.prepare(first, "brief");
        simulator.prepare(second, "brief");
        queued.forEach(Runnable::run);
        assertThat(calls).hasSize(1);
        assertThat(simulator.ready(second)).isPresent();
    }

    @Test
    void withTheFakeAiOrWhileAReplyIsPendingNothingIsCalled() {
        CandidateSimulator fake = simulator("fake", request -> THREE);
        fake.prepare(interview(3, buyer("Hello.")), "brief");
        CandidateSimulator real = simulator("openai", request -> THREE);
        real.prepare(interview(4, buyer("Hello."), candidate("Hi")), "brief"); // the candidate spoke last
        assertThat(calls).isEmpty();
    }

    private CandidateSimulator simulator(String provider, Function<LlmRequest, String> answers) {
        LlmClient client = new LlmClient() {
            public String model() {
                return "stub";
            }

            public LlmResponse complete(LlmRequest request) {
                calls.add(request);
                return new LlmResponse(answers.apply(request), "stub", request.promptVersion());
            }
        };
        Map<String, LlmResponse> store = new HashMap<>();
        LlmCache cache = new LlmCache() {
            public Optional<LlmResponse> find(String key) {
                return Optional.ofNullable(store.get(key));
            }

            public void save(String key, String promptName, LlmResponse response) {
                store.put(key, response);
            }
        };
        ObjectMapper json = new ObjectMapper();
        return new CandidateSimulator((name, version) -> new Prompt(name, version, "rules"),
                new StructuredLlmCall(client, cache, json), json, provider, Runnable::run); // runs at once
    }

    private static TranscriptTurn buyer(String text) {
        return TranscriptTurn.scriptedBuyer(text, InterviewStage.OPENING, false, Instant.now());
    }

    private static TranscriptTurn candidate(String text) {
        return TranscriptTurn.candidate(text, Instant.now());
    }

    private static Interview interview(long id, TranscriptTurn... transcript) {
        return new Interview(id, 1, "t", InterviewStatus.IN_PROGRESS, "v", List.of(transcript), false, Instant.now(),
                Instant.now(), null, null, null, null, null, null, null, false, null, null, null, null);
    }
}
