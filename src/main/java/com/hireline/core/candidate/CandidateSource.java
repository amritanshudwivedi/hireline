package com.hireline.core.candidate;

/** How a candidate entered the pipeline. */
public enum CandidateSource {
    /** A recruiter uploaded the CV; the name is read from the resume. */
    UPLOAD,
    /** The candidate applied on the job page and typed their own name and email. */
    APPLIED
}
