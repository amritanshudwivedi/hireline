package com.hireline.app.candidate;

import java.util.List;

import com.hireline.core.resume.Match;

/** The AI's reading of one resume, before code checks the quotes. */
record ResumeReading(String candidateName, List<Claim> claims) {

    ResumeReading {
        claims = List.copyOf(claims);
    }

    /** One criterion as the AI read it. */
    record Claim(String criterion, Match match, String value, String quote) {
    }
}
