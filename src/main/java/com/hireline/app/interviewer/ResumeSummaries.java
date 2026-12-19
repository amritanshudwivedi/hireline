package com.hireline.app.interviewer;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.hireline.core.port.RoundFeedbackRepository;

/** A restart while the AI was summarizing a transcript: summarize again, in the background (through the proxy). */
@Component
class ResumeSummaries {

    private final RoundFeedbackRepository feedback;
    private final SummarizeRound summarize;

    ResumeSummaries(RoundFeedbackRepository feedback, SummarizeRound summarize) {
        this.feedback = feedback;
        this.summarize = summarize;
    }

    @EventListener(ApplicationReadyEvent.class)
    void afterRestart() {
        feedback.findSummarizing().forEach(summarize::summarizeInBackground);
    }
}
