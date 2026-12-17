package com.hireline.core.resume;

/** How well a resume shows one criterion. */
public enum Match {
    /** Clear evidence. */
    YES,
    /** Some evidence, but weaker, shorter or only related. */
    PARTIAL,
    /** Not shown in the resume. */
    NO
}
