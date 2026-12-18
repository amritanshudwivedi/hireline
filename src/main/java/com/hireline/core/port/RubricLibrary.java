package com.hireline.core.port;

import com.hireline.core.interview.InterviewSpec;

/** The built-in interview specs (resources/interview/&lt;version&gt;.json): the default sales spec and older versions. */
public interface RubricLibrary {

    InterviewSpec load(String version);
}
