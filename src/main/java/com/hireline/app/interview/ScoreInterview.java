package com.hireline.app.interview;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.email.RecruiterAlerts;
import com.hireline.app.llm.LlmCallFailedException;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.core.interview.CandidateInput;
import com.hireline.core.interview.EndedBy;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.InterviewDecision;
import com.hireline.core.interview.InterviewEvidence;
import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.interview.Skill;
import com.hireline.core.interview.SkillScore;
import com.hireline.core.interview.TranscriptTurn;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.Prompt;
import com.hireline.core.port.PromptLibrary;

/**
 * Background job: one AI call rates each skill with a quote and writes the round-1 summary;
 * then code checks every quote against the candidate's own messages, checks for manipulation
 * phrases, and decides (design rule 1). A separate call from the buyer: the buyer cannot score.
 */
@Service
public class ScoreInterview {

    static final String PROMPT_NAME = "score-interview";
    static final String PROMPT_VERSION = "v4";

    private static final Logger log = LoggerFactory.getLogger(ScoreInterview.class);

    private final InterviewRepository interviews;
    private final InterviewSpecs specs;
    private final PromptLibrary prompts;
    private final StructuredLlmCall llm;
    private final ObjectMapper json;
    private final RecruiterAlerts alerts;

    public ScoreInterview(InterviewRepository interviews, InterviewSpecs specs, PromptLibrary prompts,
                          StructuredLlmCall llm, ObjectMapper json, RecruiterAlerts alerts) {
        this.alerts = alerts;
        this.interviews = interviews;
        this.specs = specs;
        this.prompts = prompts;
        this.llm = llm;
        this.json = json;
    }

    @Async
    public void scoreInBackground(long interviewId) {
        score(interviewId);
    }

    void score(long interviewId) {
        try {
            Interview interview = interviews.find(interviewId).orElseThrow();
            InterviewSpec spec = specs.forInterview(interview);
            Prompt prompt = prompts.load(PROMPT_NAME, PROMPT_VERSION);
            var result = llm.call(new LlmRequest(prompt.name(), prompt.version(), instructions(prompt.text(), spec),
                    input(interview.transcript())).about(interview.candidateId()), new InterviewScoreReader(spec.skills().size()));
            ScoredInterview scored = result.value();

            String candidateText = interview.candidateText();
            EndedBy endedBy = interview.endedBy();
            List<SkillScore> scores = new ArrayList<>();
            for (ScoredInterview.Rating rating : scored.ratings()) {
                Skill skill = spec.skills().get(rating.skillIndex());
                if (endedBy != null && endedBy.isLimit() && !interview.reached(skill.testedIn())) {
                    // Code, not the AI, knows the call never got there: whatever the AI rated is dropped.
                    scores.add(SkillScore.notReached(skill, endedBy));
                    continue;
                }
                boolean verified = InterviewEvidence.isVerified(rating.score(), rating.quote(), candidateText);
                scores.add(SkillScore.rated(skill, rating.score(), rating.quote(), rating.reason(), verified));
            }

            String note = manipulationNote(interview, scored);
            InterviewDecision.Result decision = InterviewDecision.decide(scores, note != null);
            interviews.saveScoring(interviewId, scores, scored.summary(), decision.decision(), decision.reasons(),
                    note != null, note, result.promptVersion(), result.model());
            alerts.interviewScored(interview.candidateId(), decision.decision(), note != null);
        } catch (LlmCallFailedException e) {
            failed(interviewId, e.getMessage());
        } catch (RuntimeException e) {
            log.error("Scoring interview {} failed", interviewId, e);
            failed(interviewId, "Unexpected error: " + e.getMessage());
        }
    }

    /** Even without scores, code's own phrase check still flags the interview for the recruiter. */
    private void failed(long interviewId, String error) {
        String note = interviews.find(interviewId).flatMap(ScoreInterview::phraseNote).orElse(null);
        interviews.markScoringFailed(interviewId, error, note);
    }

    /** Code's phrase check first; the AI's own flag second. Either one blocks "advance". */
    private static String manipulationNote(Interview interview, ScoredInterview scored) {
        Optional<String> phrase = phraseNote(interview);
        if (phrase.isPresent()) {
            return phrase.get();
        }
        if (scored.manipulationDetected()) {
            return "The AI assessor noticed: \"" + scored.manipulationQuote() + "\"";
        }
        return null;
    }

    private static Optional<String> phraseNote(Interview interview) {
        return interview.transcript().stream()
                .filter(turn -> turn.speaker() == TranscriptTurn.Speaker.CANDIDATE)
                .map(turn -> CandidateInput.manipulationPhrase(turn.text()))
                .flatMap(Optional::stream)
                .findFirst()
                .map(phrase -> "Phrase found in the candidate's messages: \"" + phrase + "\"");
    }

    /** The system part: the fixed rules, then the spec's description and skills. No candidate text. */
    static String instructions(String rules, InterviewSpec spec) {
        StringBuilder text = new StringBuilder(rules)
                .append("\nThe role-play: ").append(spec.title()).append(". The AI played ")
                .append(spec.personaName()).append(", ").append(spec.personaRole()).append(".\n")
                .append("\nSkills to score:\n");
        for (int i = 0; i < spec.skills().size(); i++) {
            Skill skill = spec.skills().get(i);
            text.append("- ").append(InterviewScoreReader.skillId(i)).append(": ").append(skill.name())
                    .append(". ").append(skill.description()).append('\n');
        }
        return text.toString();
    }

    /** One transcript line, in a fixed field order (as BuyerTurn.Line): the same transcript always reads the same. */
    record Line(int turn, String speaker, String text) {
    }

    /** {"transcript":[{"turn":1,"speaker":"buyer","text":…},…]}: candidate text stays a JSON string. */
    String input(List<TranscriptTurn> transcript) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("transcript", IntStream.range(0, transcript.size())
                .mapToObj(i -> new Line(i + 1, transcript.get(i).speaker().name().toLowerCase(), transcript.get(i).text()))
                .toList());
        try {
            return json.writeValueAsString(input);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
