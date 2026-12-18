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
import com.hireline.app.llm.LlmCallFailedException;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.core.interview.CandidateInput;
import com.hireline.core.interview.EndedBy;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.InterviewDecision;
import com.hireline.core.interview.InterviewEvidence;
import com.hireline.core.interview.Rubric;
import com.hireline.core.interview.Skill;
import com.hireline.core.interview.SkillScore;
import com.hireline.core.interview.TranscriptTurn;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.Prompt;
import com.hireline.core.port.PromptLibrary;
import com.hireline.core.port.RubricLibrary;

/**
 * Background job: one AI call rates each skill with a quote and writes the round-1 summary;
 * then code checks every quote against the candidate's own messages, checks for manipulation
 * phrases, and decides (design rule 1). A separate call from the buyer: the buyer cannot score.
 */
@Service
public class ScoreInterview {

    static final String PROMPT_NAME = "score-interview";
    static final String PROMPT_VERSION = "v3";

    private static final Logger log = LoggerFactory.getLogger(ScoreInterview.class);

    private final InterviewRepository interviews;
    private final RubricLibrary rubrics;
    private final PromptLibrary prompts;
    private final StructuredLlmCall llm;
    private final ObjectMapper json;

    public ScoreInterview(InterviewRepository interviews, RubricLibrary rubrics, PromptLibrary prompts,
                          StructuredLlmCall llm, ObjectMapper json) {
        this.interviews = interviews;
        this.rubrics = rubrics;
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
            Rubric rubric = rubrics.load(interview.rubricVersion());
            Prompt prompt = prompts.load(PROMPT_NAME, PROMPT_VERSION);
            var result = llm.call(new LlmRequest(prompt.name(), prompt.version(), prompt.text(),
                    input(rubric.skills(), interview.transcript())), new InterviewScoreReader(rubric.skills().size()));
            ScoredInterview scored = result.value();

            String candidateText = interview.candidateText();
            EndedBy endedBy = interview.endedBy();
            List<SkillScore> scores = new ArrayList<>();
            for (ScoredInterview.Rating rating : scored.ratings()) {
                Skill skill = rubric.skills().get(rating.skillIndex());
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

    /** {"skills":[{"id":"S1",…}],"transcript":[{"turn":1,"speaker":"buyer","text":…},…]} */
    String input(List<Skill> skills, List<TranscriptTurn> transcript) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("skills", IntStream.range(0, skills.size())
                .mapToObj(i -> Map.of("id", InterviewScoreReader.skillId(i), "name", skills.get(i).name(),
                        "description", skills.get(i).description()))
                .toList());
        input.put("transcript", IntStream.range(0, transcript.size())
                .mapToObj(i -> Map.of("turn", i + 1, "speaker", transcript.get(i).speaker().name().toLowerCase(),
                        "text", transcript.get(i).text()))
                .toList());
        try {
            return json.writeValueAsString(input);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
