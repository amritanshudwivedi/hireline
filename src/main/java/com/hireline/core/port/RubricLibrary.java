package com.hireline.core.port;

import com.hireline.core.interview.Rubric;

public interface RubricLibrary {

    Rubric load(String version);
}
