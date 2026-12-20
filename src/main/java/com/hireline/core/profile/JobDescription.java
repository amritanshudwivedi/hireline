package com.hireline.core.profile;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.hireline.core.interview.CandidateInput;

/**
 * The job description on the public job page. Drafted by the AI with the role profile, edited by the hiring
 * manager on the draft and approved with it (an approved version never changes). Candidates read it, so it is
 * plain text with limits, and it is refused if it reads like an instruction to an AI.
 *
 * @param summary          a short paragraph about the role
 * @param responsibilities what the person will do, one line each
 * @param lookingFor       what we look for, one line each
 */
public record JobDescription(String summary, List<String> responsibilities, List<String> lookingFor) {

    public static final int MAX_SUMMARY = 800;
    public static final int MAX_LINE = 200;
    public static final int MIN_LINES = 2;
    public static final int MAX_LINES = 8;

    public JobDescription {
        summary = summary == null ? "" : CandidateInput.clean(summary).strip();
        responsibilities = lines(responsibilities);
        lookingFor = lines(lookingFor);
    }

    /** Empty problems means it can be saved. */
    public List<String> problems() {
        List<String> problems = new ArrayList<>();
        if (summary.isBlank()) {
            problems.add("The job description needs a summary.");
        } else if (summary.length() > MAX_SUMMARY) {
            problems.add("The job summary must be " + MAX_SUMMARY + " characters or fewer (it has " + summary.length() + ").");
        }
        check(problems, "What you will do", responsibilities);
        check(problems, "What we look for", lookingFor);
        phrase(summary).ifPresent(found -> problems.add(instruction("The job summary", found)));
        problems.addAll(protectedTraitProblems());
        return problems;
    }

    /** The job page is public: who a person is is never asked for there either (review, 20 Dec). Checked on approve too. */
    public List<String> protectedTraitProblems() {
        List<String> problems = new ArrayList<>();
        ProtectedTrait.phrase(summary).ifPresent(found -> problems.add(ProtectedTrait.problem("The job summary", found)));
        for (var part : List.of(java.util.Map.entry("What you will do", responsibilities),
                java.util.Map.entry("What we look for", lookingFor))) {
            for (String line : part.getValue()) {
                ProtectedTrait.phrase(line).ifPresent(found -> problems.add(
                        ProtectedTrait.problem("A line in \"" + part.getKey() + "\"", found)));
            }
        }
        return problems;
    }

    private static void check(List<String> problems, String label, List<String> lines) {
        if (lines.size() < MIN_LINES || lines.size() > MAX_LINES) {
            problems.add("\"" + label + "\" needs " + MIN_LINES + " to " + MAX_LINES + " lines (it has " + lines.size() + ").");
        }
        for (String line : lines) {
            if (line.length() > MAX_LINE) {
                problems.add("A line in \"" + label + "\" is over " + MAX_LINE + " characters: \"" + line.substring(0, 40) + "…\"");
            }
            phrase(line).ifPresent(found -> problems.add(instruction("\"" + label + "\"", found)));
        }
    }

    private static Optional<String> phrase(String text) {
        return CandidateInput.manipulationPhrase(text);
    }

    private static String instruction(String label, String found) {
        return label + " reads like an instruction to an AI (\"" + found + "\"). Describe the job only.";
    }

    /** Trimmed, cleaned, blank lines and list markers ("- ", "• ") dropped. */
    private static List<String> lines(List<String> lines) {
        if (lines == null) {
            return List.of();
        }
        return lines.stream().filter(line -> line != null)
                .map(line -> CandidateInput.clean(line).strip().replaceFirst("^[-•*]\\s*", "").strip())
                .filter(line -> !line.isEmpty()).toList();
    }
}
