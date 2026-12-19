package com.hireline.app.email;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.hireline.core.candidate.Stage;
import com.hireline.app.qa.QaLinks;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.email.EmailKind;
import com.hireline.core.email.EmailMessage;
import com.hireline.core.email.EmailTemplate;
import com.hireline.core.port.EmailOutbox;
import com.hireline.core.port.EmailTemplates;

/** Renders a template and puts the email in the outbox; the sender delivers it once it is due. */
@Service
public class QueueEmail {

    private static final Logger log = LoggerFactory.getLogger(QueueEmail.class);

    private final EmailTemplates templates;
    private final EmailOutbox outbox;
    private final CandidateRepository candidates;
    private final QaLinks qaLinks;

    public QueueEmail(EmailTemplates templates, EmailOutbox outbox, CandidateRepository candidates, QaLinks qaLinks) {
        this.templates = templates;
        this.outbox = outbox;
        this.candidates = candidates;
        this.qaLinks = qaLinks;
    }

    /** Empty if the candidate has no email address: nothing to send, and that is not an error. */
    /** @param forStage the stage a stage email is for; null for others */
    public Optional<EmailMessage> queue(long candidateId, String toAddress, EmailKind kind, Stage forStage,
                                        Map<String, String> values, Duration delay) {
        if (toAddress == null || toAddress.isBlank()) {
            log.info("Candidate {} has no email address; {} email not queued", candidateId, kind);
            return Optional.empty();
        }
        EmailTemplate.Rendered email = templates.load(kind).render(withAskLink(candidateId, kind, values));
        return Optional.of(outbox.queue(candidateId, kind, forStage, toAddress.strip(), email.subject(), email.body(), delay));
    }

    /**
     * Every email to a candidate may link their Q&A page as {{askLink}} (step 11), added here in one place rather
     * than by each sender. Not in an email to the interviewer: that link is the candidate's private one.
     */
    private Map<String, String> withAskLink(long candidateId, EmailKind kind, Map<String, String> values) {
        if (kind == EmailKind.INTERVIEWER_BOOKING || values.containsKey("askLink")) {
            return values;
        }
        return candidates.find(candidateId).map(candidate -> {
            Map<String, String> all = new HashMap<>(values);
            all.put("askLink", qaLinks.link(candidate));
            return (Map<String, String>) all;
        }).orElse(values);
    }
}
