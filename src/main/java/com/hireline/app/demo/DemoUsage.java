package com.hireline.app.demo;

import java.math.BigDecimal;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.hireline.app.usage.UsageMeter;
import com.hireline.core.port.LlmUsageLog;
import com.hireline.core.usage.Feature;
import com.hireline.core.usage.LlmUsage;

/**
 * The AI usage the seeded AI results would have cost (21 Dec, from the user), so the AI usage page shows spend per
 * feature, per goal and per hire. One PAID row per seeded AI answer: resume reads, interview scorings, profile drafts,
 * intake questions, the transcript summary and the Q&A answers (the seeded buyer lines are scripted, so no interview
 * turns). Tokens are made-up estimates from the text sizes, priced at the configured price of {@link #MODEL}, the
 * demo's usual provider; the seeded results themselves still record model "seed". No AI is called.
 */
@Component
@Profile("demo")
class DemoUsage {

    /** The model the demo usually runs on; its price comes from hireline.usage.prices (none: no cost recorded). */
    static final String MODEL = "deepseek-flash";

    private final LlmUsageLog usageLog;
    private final UsageMeter meter;

    DemoUsage(LlmUsageLog usageLog, UsageMeter meter) {
        this.usageLog = usageLog;
        this.meter = meter;
    }

    void resumeRead(long candidateId, String resume, int criteria) {
        paid("extract-resume-facts", candidateId, null, 1400 + resume.length() / 4, 110L * criteria);
    }

    void interviewScored(long candidateId, int transcriptChars) {
        paid("score-interview", candidateId, null, 2600 + transcriptChars / 4, 700);
    }

    void profileDrafted(long goalId) {
        paid("draft-role-profile", null, goalId, 2400, 2600);
    }

    void intakeTurn(long goalId, int questionsSoFar) {
        paid("intake-turn", null, goalId, 900 + 160L * questionsSoFar, 90);
    }

    void roundSummarized(long candidateId, int transcriptChars) {
        paid("summarize-round", candidateId, null, 1500 + transcriptChars / 4, 380);
    }

    void questionAnswered(long candidateId) {
        paid("answer-candidate-question", candidateId, null, 2200, 180);
    }

    private void paid(String prompt, Long candidateId, Long goalId, long in, long out) {
        BigDecimal cost = meter.priceOf(MODEL).map(p -> p.cost(in, out)).orElse(null);
        usageLog.record(new LlmUsage(prompt, Feature.of(prompt), MODEL, LlmUsage.Outcome.PAID, candidateId, goalId,
                in, out, cost));
    }
}
