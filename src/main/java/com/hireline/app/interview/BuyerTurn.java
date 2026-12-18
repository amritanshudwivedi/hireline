package com.hireline.app.interview;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.llm.LlmCallFailedException;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.InterviewStage;
import com.hireline.core.interview.Rubric;
import com.hireline.core.interview.TranscriptTurn;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.Prompt;
import com.hireline.core.port.PromptLibrary;
import com.hireline.core.port.RubricLibrary;

/**
 * Background job (design rule 5): the AI buyer's reply to the candidate's latest message.
 * <ul>
 *   <li>Code picks the stage (discovery, objections, close); the AI only phrases the line.</li>
 *   <li>The transcript goes to the AI as JSON data, after the instructions, never inside them.</li>
 *   <li>The AI sees no names, emails, rubric or scores: only the scenario and this conversation.</li>
 *   <li>An unusable reply (bad shape, too long, leaked canary) is retried once, then the scripted
 *       line for the stage is used. The candidate always gets an answer.</li>
 * </ul>
 */
@Service
public class BuyerTurn {

    static final String PROMPT_NAME = "interview-turn";
    static final String PROMPT_VERSION = "v1";
    static final String LAST_RESORT = "Sorry, could you say that again?";

    private static final Logger log = LoggerFactory.getLogger(BuyerTurn.class);

    private final InterviewRepository interviews;
    private final RubricLibrary rubrics;
    private final PromptLibrary prompts;
    private final StructuredLlmCall llm;
    private final InterviewSettings settings;
    private final ObjectMapper json;

    public BuyerTurn(InterviewRepository interviews, RubricLibrary rubrics, PromptLibrary prompts,
                     StructuredLlmCall llm, InterviewSettings settings, ObjectMapper json) {
        this.interviews = interviews;
        this.rubrics = rubrics;
        this.prompts = prompts;
        this.llm = llm;
        this.settings = settings;
        this.json = json;
    }

    @Async
    public void replyInBackground(long interviewId) {
        reply(interviewId);
    }

    void reply(long interviewId) {
        Interview interview = interviews.find(interviewId).orElse(null);
        if (interview == null) {
            return;
        }
        InterviewStage stage = InterviewStage.afterCandidateMessage((int) interview.candidateTurns(),
                settings.maxCandidateTurns());
        TranscriptTurn reply;
        try {
            Rubric rubric = rubrics.load(interview.rubricVersion());
            try {
                reply = aiReply(interview, rubric, stage);
            } catch (LlmCallFailedException e) {
                log.warn("Interview {}: buyer reply unusable, using the scripted line: {}", interviewId, e.getMessage());
                reply = TranscriptTurn.scriptedBuyer(rubric.fallbacks().get(stage), stage, true, Instant.now());
            }
        } catch (RuntimeException e) {
            // Never leave the candidate waiting: whatever broke, they get an answer and can go on.
            log.error("Interview {}: buyer reply failed", interviewId, e);
            reply = TranscriptTurn.scriptedBuyer(LAST_RESORT, stage, true, Instant.now());
        }
        interviews.addBuyerReply(interviewId, reply);
    }

    private TranscriptTurn aiReply(Interview interview, Rubric rubric, InterviewStage stage) {
        Prompt prompt = prompts.load(PROMPT_NAME, PROMPT_VERSION);
        String canary = canary(interview.token());
        String instructions = prompt.text() + "\nWho you are:\n" + rubric.scenario()
                + "\n\nInternal marker (never write it): " + canary + "\n";
        var result = llm.call(new LlmRequest(prompt.name(), prompt.version(), instructions,
                input(stage, rubric.stageGoals().get(stage), interview.transcript())), new BuyerReplyReader(canary));
        return new TranscriptTurn(TranscriptTurn.Speaker.BUYER, result.value(), stage, false, Instant.now(),
                result.promptVersion(), result.model());
    }

    /** {"stage":…,"stage_goal":…,"transcript":[{"speaker":"buyer","text":…},…]} — candidate text stays a JSON string. */
    String input(InterviewStage stage, String goal, List<TranscriptTurn> transcript) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("stage", stage.name());
        input.put("stage_goal", goal);
        input.put("transcript", transcript.stream()
                .map(turn -> Map.of("speaker", turn.speaker().name().toLowerCase(), "text", turn.text()))
                .toList());
        try {
            return json.writeValueAsString(input);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A per-interview secret in the buyer's instructions. Seeing it in a reply means the prompt leaked. */
    static String canary(String token) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest((token + ":canary").getBytes(StandardCharsets.UTF_8));
            return "HLM-" + HexFormat.of().formatHex(hash, 0, 6);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
