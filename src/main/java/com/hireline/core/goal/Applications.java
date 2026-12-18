package com.hireline.core.goal;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Whether a job takes applications. Separate from the hiring deadline: applications often close
 * earlier, and reopening must not move the goal.
 *
 * @param open      the recruiter's switch
 * @param closeOn   last day to apply, or null for no end date
 * @param changedBy who last changed it (null if never changed)
 */
public record Applications(boolean open, LocalDate closeOn, String changedBy, Instant changedAt) {

    /** Open, and the close date (if any) not yet passed. Also needs an approved profile; see the job page. */
    public boolean acceptingOn(LocalDate today) {
        return open && (closeOn == null || !today.isAfter(closeOn));
    }
}
