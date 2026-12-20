package com.hireline.app.candidate;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.hireline.app.llm.LlmCallFailedException;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.CandidateSource;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.Prompt;
import com.hireline.core.port.PromptLibrary;
import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.port.ResumeScoreRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.resume.QuoteCheck;
import com.hireline.core.resume.ResumeFact;
import com.hireline.core.scoring.ResumeScorer;
import com.hireline.core.scoring.ResumeScore;

/**
 * Background job: bring a candidate up to date with the goal's latest approved profile.
 * <ol>
 *   <li>Ask the AI only about criteria with no saved fact yet: all of them for a new resume,
 *       only the added ones after a new profile version (design rule 2: pull facts once).</li>
 *   <li>Check every new quote against the resume text.</li>
 *   <li>Score in code from all saved facts (design rule 1: the AI never scores).</li>
 * </ol>
 * Safe to run again for the same candidate: with nothing missing it only re-scores.
 */
@Service
public class ScreenCandidate {

    static final String PROMPT_NAME = "extract-resume-facts";
    static final String PROMPT_VERSION = "v1";

    private static final Logger log = LoggerFactory.getLogger(ScreenCandidate.class);

    private final CandidateRepository candidates;
    private final ResumeFactRepository facts;
    private final ResumeScoreRepository scores;
    private final RoleProfileRepository profiles;
    private final PromptLibrary prompts;
    private final StructuredLlmCall llm;
    private final TransactionTemplate tx;

    public ScreenCandidate(CandidateRepository candidates, ResumeFactRepository facts, ResumeScoreRepository scores,
                           RoleProfileRepository profiles, PromptLibrary prompts, StructuredLlmCall llm,
                           TransactionTemplate tx) {
        this.candidates = candidates;
        this.facts = facts;
        this.scores = scores;
        this.profiles = profiles;
        this.prompts = prompts;
        this.llm = llm;
        this.tx = tx;
    }

    /** Returns at once; the candidate moves to DONE or FAILED when done (design rule 5). */
    @Async
    public void screenInBackground(long candidateId) {
        screen(candidateId);
    }

    void screen(long candidateId) {
        try {
            Candidate candidate = candidates.find(candidateId).orElseThrow();
            RoleProfile profile = profiles.findLatestApproved(candidate.goalId())
                    .orElseThrow(() -> new IllegalStateException("Goal " + candidate.goalId() + " has no approved profile"));

            List<ResumeFact> known = facts.findByCandidate(candidateId);
            Set<String> knownCriteria = known.stream().map(ResumeFact::criterion).collect(Collectors.toSet());
            List<String> missing = profile.criteria().stream()
                    .filter(c -> c.importance().isResumeCheck()) // critical-to-hire: a CV cannot prove it
                    .map(Criterion::name)
                    .filter(name -> !knownCriteria.contains(name))
                    .toList();

            List<ResumeFact> newFacts = List.of();
            String name = candidate.name();
            if (!missing.isEmpty()) {
                candidates.markFactsExtracting(candidateId);
                Prompt prompt = prompts.load(PROMPT_NAME, PROMPT_VERSION);
                var result = llm.call(
                        new LlmRequest(prompt.name(), prompt.version(), prompt.text(), input(missing, candidate.resumeText())).about(candidate.id()),
                        new ResumeReadingReader(missing));
                newFacts = result.value().claims().stream()
                        .map(claim -> new ResumeFact(
                                claim.criterion(),
                                claim.match(),
                                claim.value(),
                                claim.quote(),
                                QuoteCheck.isInResume(claim.quote(), candidate.resumeText()),
                                result.promptVersion(),
                                result.model()))
                        .toList();
                // An applicant typed their own name; only an uploaded CV takes the name the AI read.
                if (candidate.source() == CandidateSource.UPLOAD && result.value().candidateName() != null) {
                    name = result.value().candidateName();
                }
            }

            List<ResumeFact> all = new ArrayList<>(known);
            all.addAll(newFacts);
            ResumeScore score = ResumeScorer.score(profile.criteria(), all);

            List<ResumeFact> toSave = newFacts;
            String finalName = name;
            tx.executeWithoutResult(status -> {
                facts.addMissing(candidateId, toSave);
                scores.save(candidateId, profile.version(), score);
                candidates.markFactsDone(candidateId, finalName);
            });
        } catch (LlmCallFailedException e) {
            candidates.markFactsFailed(candidateId, e.getMessage());
        } catch (RuntimeException e) {
            // Never leave a candidate stuck in EXTRACTING.
            log.error("Screening candidate {} failed", candidateId, e);
            candidates.markFactsFailed(candidateId, "Unexpected error: " + e.getMessage());
        }
    }

    /** Only criterion names go to the AI: not weights or must/nice, which are the code's business. */
    static String input(List<String> criteria, String resumeText) {
        StringBuilder text = new StringBuilder("Criteria:\n");
        IntStream.range(0, criteria.size()).forEach(i ->
                text.append(ResumeReadingReader.criterionId(i)).append(": ").append(criteria.get(i)).append('\n'));
        return text.append("\nResume:\n\"\"\"\n").append(resumeText).append("\n\"\"\"\n").toString();
    }
}
