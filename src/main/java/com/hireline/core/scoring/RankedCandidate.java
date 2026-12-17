package com.hireline.core.scoring;

import com.hireline.core.candidate.Candidate;

/** A row of the ranked list. score is null until the candidate has been scored against the current version. */
public record RankedCandidate(Candidate candidate, ResumeScore score) {
}
