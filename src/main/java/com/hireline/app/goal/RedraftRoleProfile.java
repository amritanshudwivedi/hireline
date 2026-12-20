package com.hireline.app.goal;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.ProtectedTrait;
import com.hireline.core.profile.RoleProfile;

/**
 * The recruiter corrects what the AI assumed, and the AI drafts the profile again with those corrections.
 * Only a draft can be redrafted: approved versions never change (start a new version first).
 */
@Service
public class RedraftRoleProfile {

    static final int MAX_LINES = 20;
    static final int MAX_LINE_LENGTH = 300;

    private final GoalRepository goals;
    private final RoleProfileRepository profiles;
    private final DraftRoleProfile drafter;

    public RedraftRoleProfile(GoalRepository goals, RoleProfileRepository profiles, DraftRoleProfile drafter) {
        this.goals = goals;
        this.profiles = profiles;
        this.drafter = drafter;
    }

    /** Returns at once; the goal is DRAFTING until the new draft is in (design rule 5). */
    public void redraft(long goalId, List<String> corrections) {
        List<String> lines = corrections == null ? List.of()
                : corrections.stream().map(String::strip).filter(line -> !line.isEmpty()).distinct().toList();
        check(lines);

        HiringGoal goal = goals.find(goalId).orElseThrow(() -> new InvalidInputException("No goal " + goalId));
        if (goal.aiDraftStatus() == AiDraftStatus.DRAFTING) {
            throw new InvalidInputException("The AI is already drafting this profile.");
        }
        RoleProfile latest = profiles.findLatest(goalId)
                .orElseThrow(() -> new InvalidInputException("This goal has no role profile yet."));
        if (latest.isApproved()) {
            throw new InvalidInputException("Version " + latest.version()
                    + " is approved and cannot change. Start a new version to redraft.");
        }
        // The box also sends back the AI's own assumptions, which may explain a refusal in the same words
        // ("a male candidate under 28 was not turned into a criterion"), and lines already accepted by an earlier
        // redraft (change() resends them): only new text the recruiter wrote is checked.
        List<String> traits = lines.stream()
                .filter(line -> !goal.aiDraftAssumptions().contains(line) && !goal.recruiterAssumptions().contains(line))
                .flatMap(line -> ProtectedTrait.phrase(line).map(phrase -> traitProblem(line, phrase)).stream())
                .toList();
        if (!traits.isEmpty()) {
            throw new InvalidInputException(traits);
        }
        goals.startRedraft(goalId, lines);
        drafter.draftInBackground(goalId);
    }

    /**
     * "Tell the AI what to change": the manager's request goes last, after their earlier corrections, so it wins.
     * Save the form first: the AI gets the draft as saved, with the manager's edits, and keeps what it does not change.
     * The AI's unconfirmed assumptions are not sent as corrections: the AI states them again if still needed.
     */
    public void change(long goalId, String instruction) {
        checkInstruction(instruction);
        HiringGoal goal = goals.find(goalId).orElseThrow(() -> new InvalidInputException("No goal " + goalId));
        List<String> lines = new ArrayList<>(goal.recruiterAssumptions());
        lines.remove(instruction.strip());
        lines.add(instruction.strip());
        redraft(goalId, lines);
    }

    /** Before anything is saved, so a bad request changes nothing. */
    public static void checkInstruction(String instruction) {
        if (instruction == null || instruction.isBlank()) {
            throw new InvalidInputException("Write what the AI should change, e.g. \"make it more senior\".");
        }
        if (instruction.strip().length() > MAX_LINE_LENGTH) {
            throw new InvalidInputException("Keep the request under " + MAX_LINE_LENGTH + " characters.");
        }
        ProtectedTrait.phrase(instruction).ifPresent(phrase -> {
            throw new InvalidInputException(traitProblem(instruction.strip(), phrase));
        });
    }

    /** The same words as a criterion gets ("is about who a person is"), so the rule reads the same everywhere. */
    private static String traitProblem(String line, String phrase) {
        return ProtectedTrait.problem("'" + line + "'", phrase) + " Take it out and redraft.";
    }

    private static void check(List<String> lines) {
        List<String> problems = new ArrayList<>();
        if (lines.isEmpty()) {
            problems.add("Add at least one correction or note for the AI.");
        }
        if (lines.size() > MAX_LINES) {
            problems.add("Keep it to " + MAX_LINES + " lines or fewer.");
        }
        if (lines.stream().anyMatch(line -> line.length() > MAX_LINE_LENGTH)) {
            problems.add("Keep each line under " + MAX_LINE_LENGTH + " characters.");
        }
        if (!problems.isEmpty()) {
            throw new InvalidInputException(problems);
        }
    }
}
