package com.hireline.app.manager;

import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.hireline.core.manager.ManagerDecision;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.port.ManagerRepository;

/** The hiring manager's private link for a goal, and their decision the recruiter has not acted on yet. */
@Component
public class ManagerLinks {

    private final ManagerRepository manager;
    private final String publicBaseUrl;

    public ManagerLinks(ManagerRepository manager, @Value("${hireline.public-base-url}") String publicBaseUrl) {
        this.manager = manager;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    }

    public String link(long goalId) {
        return publicBaseUrl + "/manager/" + manager.token(goalId);
    }

    /** The manager's newest confirmed decision, while the candidate is still in the stage it was made in. */
    public Optional<ManagerDecision> pending(Candidate candidate) {
        return manager.decisionsFor(candidate.id()).stream()
                .filter(d -> d.status() == ManagerDecision.Status.CONFIRMED).findFirst()
                .filter(d -> d.forStage() == candidate.stage());
    }
}
