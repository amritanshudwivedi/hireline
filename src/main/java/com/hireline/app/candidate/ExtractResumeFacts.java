package com.hireline.app.candidate;

import java.util.List;
import java.util.stream.IntStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.hireline.app.llm.LlmCallFailedException;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.Prompt;
import com.hireline.core.port.PromptLibrary;
import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.resume.QuoteCheck;
import com.hireline.core.resume.ResumeFact;

/**
 * Background job: the AI reads a resume against each criterion and quotes its evidence.
 * Code then checks every quote against the resume text. Facts are saved once and reused
 * for scoring (design rule 2); the AI never scores.
 */
@Service
public class ExtractResumeFacts {

    static final String PROMPT_NAME = "extract-resume-facts";
    static final String PROMPT_VERSION = "v1";

    private static final Logger log = LoggerFactory.getLogger(ExtractResumeFacts.class);

    private final CandidateRepository candidates;
    private final ResumeFactRepository facts;
    private final PromptLibrary prompts;
    private final StructuredLlmCall llm;
    private final TransactionTemplate tx;

    public ExtractResumeFacts(CandidateRepository candidates, ResumeFactRepository facts, PromptLibrary prompts,
                              StructuredLlmCall llm, TransactionTemplate tx) {
        this.candidates = candidates;
        this.facts = facts;
        this.prompts = prompts;
        this.llm = llm;
        this.tx = tx;
    }

    /** Returns at once; the candidate moves to DONE or FAILED when done (design rule 5). */
    @Async
    public void extractInBackground(long candidateId, List<String> criteria) {
        extract(candidateId, criteria);
    }

    void extract(long candidateId, List<String> criteria) {
        try {
            Candidate candidate = candidates.find(candidateId).orElseThrow();
            Prompt prompt = prompts.load(PROMPT_NAME, PROMPT_VERSION);
            var result = llm.call(
                    new LlmRequest(prompt.name(), prompt.version(), prompt.text(), input(criteria, candidate.resumeText())),
                    new ResumeReadingReader(criteria));

            List<ResumeFact> checked = result.value().claims().stream()
                    .map(claim -> new ResumeFact(
                            claim.criterion(),
                            claim.match(),
                            claim.value(),
                            claim.quote(),
                            QuoteCheck.isInResume(claim.quote(), candidate.resumeText()),
                            result.promptVersion(),
                            result.model()))
                    .toList();
            String name = result.value().candidateName() != null ? result.value().candidateName() : candidate.name();

            tx.executeWithoutResult(status -> {
                facts.replaceAll(candidateId, checked);
                candidates.markFactsDone(candidateId, name);
            });
        } catch (LlmCallFailedException e) {
            candidates.markFactsFailed(candidateId, e.getMessage());
        } catch (RuntimeException e) {
            // Never leave a candidate stuck in EXTRACTING.
            log.error("Reading resume of candidate {} failed", candidateId, e);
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
