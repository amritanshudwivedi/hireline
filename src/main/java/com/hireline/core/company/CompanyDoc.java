package com.hireline.core.company;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.hireline.core.interview.CandidateInput;

/**
 * A document about the hiring company (step 11): the company, its sales department, or the team the hires join.
 * It goes into AI prompts as data and answers candidates' questions, so it is plain text with limits and is refused
 * if it reads like an instruction to an AI. Add-only: a replacement is a new version.
 */
public record CompanyDoc(long id, Kind kind, int version, String title, String body, Instant createdAt) {

    public static final int MAX_TITLE = 120;
    public static final int MAX_BODY = 4000;

    public enum Kind {
        COMPANY("Company"), DEPARTMENT("Sales department"), TEAM("Team the hires join");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** The source id the Q&A answers cite, e.g. "team". */
        public String sourceId() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** What is wrong with a document before it is saved; empty when it can be saved. */
    public static List<String> problems(String title, String body) {
        List<String> problems = new ArrayList<>();
        String t = title == null ? "" : title.strip();
        String b = body == null ? "" : body.strip();
        if (t.isEmpty()) {
            problems.add("Give the document a title.");
        } else if (t.length() > MAX_TITLE) {
            problems.add("The title is " + t.length() + " characters; at most " + MAX_TITLE + ".");
        }
        if (b.isEmpty()) {
            problems.add("The document is empty.");
        } else if (b.length() > MAX_BODY) {
            problems.add("The document is " + b.length() + " characters; at most " + MAX_BODY + ". Keep the facts a candidate or the AI needs.");
        }
        CandidateInput.manipulationPhrase(t + "\n" + b).ifPresent(found -> problems.add(
                "The document reads like an instruction to an AI (\"" + found + "\"). Describe the company only."));
        return problems;
    }
}
