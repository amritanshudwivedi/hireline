package com.hireline.app.candidate;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.hireline.core.port.RejectionFeedbackDrafts;

/**
 * A restart while the AI was drafting rejection feedback: mark it FAILED, so the form shows "Draft again" (the
 * recruiter is on the page and asks again; drafting it again unasked would only spend money).
 */
@Component
class FailInterruptedFeedbackDrafts {

    private final RejectionFeedbackDrafts drafts;

    FailInterruptedFeedbackDrafts(RejectionFeedbackDrafts drafts) {
        this.drafts = drafts;
    }

    @EventListener(ApplicationReadyEvent.class)
    void afterRestart() {
        drafts.failInterrupted();
    }
}
