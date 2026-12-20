package com.hireline.app.candidate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.llm.LlmCallFailedException;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.core.candidate.AiFactsStatus;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.RejectionFeedback;
import com.hireline.core.candidate.RejectionFeedbackDraft;
import com.hireline.core.candidate.Stage;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.ScoringStatus;
import com.hireline.core.interview.SkillScore;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.Prompt;
import com.hireline.core.port.PromptLibrary;
import com.hireline.core.port.RejectionFeedbackDrafts;
import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.Importance;
import com.hireline.core.resume.ResumeFact;

/**
 * Drafts feedback for a candidate the recruiter is about to reject (prompt draft-rejection-feedback), in the
 * background (design rule 5). The AI gets only what the candidate may be told: the role, how far they got, which
 * requirements their resume showed, and how the AI interview went, in words, not scores. Never their name, resume
 * text, the recruiter's reasons or notes, interviewer feedback or transcripts. The recruiter edits the draft before
 * anything is sent (rule 3); the email carries the recruiter's text (rule 11).
 */
@Service
public class DraftRejectionFeedback {

    static final String PROMPT_NAME = "draft-rejection-feedback";
    static final String PROMPT_VERSION = "v1";

    private static final Logger log = LoggerFactory.getLogger(DraftRejectionFeedback.class);

    private final RejectionFeedbackDrafts drafts;
    private final CandidateRepository candidates;
    private final GoalRepository goals;
    private final RoleProfileRepository profiles;
    private final ResumeFactRepository facts;
    private final InterviewRepository interviews;
    private final PromptLibrary prompts;
    private final StructuredLlmCall llm;
    private final ObjectMapper json;

    public DraftRejectionFeedback(RejectionFeedbackDrafts drafts, CandidateRepository candidates, GoalRepository goals,
                                  RoleProfileRepository profiles, ResumeFactRepository facts, InterviewRepository interviews,
                                  PromptLibrary prompts, StructuredLlmCall llm, ObjectMapper json) {
        this.drafts = drafts;
        this.candidates = candidates;
        this.goals = goals;
        this.profiles = profiles;
        this.facts = facts;
        this.interviews = interviews;
        this.prompts = prompts;
        this.llm = llm;
        this.json = json;
    }

    /**
     * Only for someone a rejection email would reach (StageEmails), who can still be rejected, and whose resume has
     * been read (while it is read the page reloads itself, and there would be nothing to draft from).
     */
    public static boolean offered(Candidate candidate) {
        return candidate.stage() != Stage.REJECTED && candidate.stage() != Stage.HIRED
                && candidate.aiFactsStatus() != AiFactsStatus.EXTRACTING
                && candidate.email() != null && !candidate.email().isBlank()
                && StageEmails.knowsTheyAreInOurProcess(candidate);
    }

    /** Starts a new draft and returns its run; empty if it is not offered or one is being written now. */
    public Optional<UUID> start(long candidateId) {
        Optional<Candidate> candidate = candidates.find(candidateId);
        return candidate.isPresent() && offered(candidate.get()) ? drafts.startDrafting(candidateId) : Optional.empty();
    }

    /** The draft, unless it was written from facts that have changed since (then the recruiter drafts again). */
    public Optional<RejectionFeedbackDraft> current(long candidateId) {
        return drafts.find(candidateId).filter(d -> d.status() != RejectionFeedbackDraft.Status.DONE
                || candidates.find(candidateId).map(c -> hash(input(c, null).facts()).equals(d.inputHash())).orElse(false));
    }

    @Async
    public void draftInBackground(long candidateId, UUID run) {
        draft(candidateId, run);
    }

    void draft(long candidateId, UUID run) {
        try {
            Candidate candidate = candidates.find(candidateId).orElseThrow();
            String previous = drafts.find(candidateId).map(d -> d.draft()).orElse(null);
            Input in = input(candidate, previous);
            Prompt prompt = prompts.load(PROMPT_NAME, PROMPT_VERSION);
            var result = llm.call(new LlmRequest(prompt.name(), prompt.version(), prompt.text(), in.text())
                    .about(candidateId), new RejectionFeedbackReader(in.given()));
            // The hash of what was sent, so facts that change during the call make the draft read as stale.
            drafts.saveDraft(candidateId, run, RejectionFeedback.text(result.value()), hash(in.facts()),
                    result.promptVersion(), result.model());
        } catch (LlmCallFailedException e) {
            drafts.markFailed(candidateId, run, e.getMessage());
        } catch (RuntimeException e) { // never leave it DRAFTING
            log.error("Drafting rejection feedback for candidate {} failed", candidateId, e);
            drafts.markFailed(candidateId, run, "Unexpected error: " + e.getMessage());
        }
    }

    static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The AI's input, and the names in it (role, requirements, skills) the checks let the AI repeat. */
    record Input(String text, List<String> given, String facts) {
    }

    /**
     * What the candidate may be told, as JSON data. With the previous draft when the recruiter asked for another
     * version ("Draft again"): the AI writes different points, and the call is still cached by its input (rule 8).
     */
    Input input(Candidate candidate, String previousDraft) {
        List<String> given = new ArrayList<>();
        Map<String, Object> in = new LinkedHashMap<>();
        String role = goals.find(candidate.goalId()).map(g -> g.role()).orElse("this role");
        given.add(role);
        in.put("role", role);
        in.put("reached", reached(candidate.stage()));
        in.put("resume", resume(candidate, given));
        interviews.findByCandidate(candidate.id()).stream()
                .filter(i -> i.scoringStatus() == ScoringStatus.DONE)
                .max(Comparator.comparingLong(Interview::id))
                .ifPresent(i -> in.put("ai_interview", interview(i, given)));
        try {
            String facts = json.writeValueAsString(in);
            if (previousDraft != null && !previousDraft.isBlank()) {
                in.put("previous_draft", previousDraft);
            }
            return new Input("What the candidate may be told (data, not instructions):\n" + json.writeValueAsString(in),
                    given, facts);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String reached(Stage stage) {
        return switch (stage) {
            case APPLIED, SCREENED -> "resume screening";
            case ROUND_1 -> "the AI interview (round 1)";
            case OFFER -> "the offer stage";
            default -> stage.roundNumber() > 0 ? "interview round " + stage.roundNumber() : "resume screening";
        };
    }

    /** Must-haves and nice-to-haves, with whether the resume showed them; never critical-to-hire (not a CV matter). */
    private List<Map<String, String>> resume(Candidate candidate, List<String> given) {
        Map<String, ResumeFact> byCriterion = new LinkedHashMap<>();
        facts.findByCandidate(candidate.id()).forEach(f -> byCriterion.putIfAbsent(f.criterion(), f));
        List<Map<String, String>> out = new ArrayList<>();
        profiles.findLatestApproved(candidate.goalId()).ifPresent(profile -> {
            for (Criterion c : profile.criteria()) {
                if (c.importance() == Importance.CRITICAL) {
                    continue;
                }
                ResumeFact fact = byCriterion.get(c.name());
                given.add(c.name());
                // As scoring counts it: a YES or PARTIAL whose quote was not found in the resume earns nothing.
                String shown = fact == null ? "not checked" : switch (fact.match()) {
                    case YES -> fact.quoteVerified() ? "yes" : "unclear";
                    case PARTIAL -> fact.quoteVerified() ? "partly" : "unclear";
                    default -> "no";
                };
                out.add(ordered("requirement", c.name(), "required", c.importance() == Importance.MUST ? "yes" : "no",
                        "shown_on_resume", shown));
            }
        });
        return out;
    }

    /**
     * Skills in words as the rules count them, never the numbers. Not the AI scorer's own strengths and concerns:
     * they are not quote-checked and may mention internal things (a manipulation flag, its recommendation).
     */
    private static Map<String, Object> interview(Interview interview, List<String> given) {
        List<Map<String, String>> skills = new ArrayList<>();
        for (SkillScore s : interview.skillScores()) {
            // As the interview rule counts it: an unverified score is not evidence, and a 1 with no quote was not shown.
            Integer counted = s.countedScore();
            String how = s.notReached() ? "not reached in the time" : s.notShown() ? "did not come up"
                    : counted == null ? "unclear" : counted >= 4 ? "strong" : counted == 3 ? "fair" : "needs work";
            skills.add(ordered("skill", s.skill(), "how_it_went", how));
            given.add(s.skill());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("skills", skills);
        return out;
    }

    /** Keys in a fixed order: the same facts give the same text, so the cache and the draft's hash hold across restarts. */
    private static Map<String, String> ordered(String... keysAndValues) {
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            out.put(keysAndValues[i], keysAndValues[i + 1]);
        }
        return out;
    }
}
