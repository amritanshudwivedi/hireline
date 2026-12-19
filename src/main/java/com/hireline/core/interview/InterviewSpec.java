package com.hireline.core.interview;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.hireline.core.profile.Importance;

/**
 * What one role's AI interview is about. Code owns the skeleton ({@link InterviewStage}), the limits and the
 * scoring rule; the spec fills in who the AI plays, what each part covers and which skills count.
 * The built-in sales spec (resources/interview/*.json) is the default; the AI drafts one per role profile,
 * the recruiter edits and approves it with the profile, and approved versions never change.
 *
 * <p>Spec text goes into the AI's instructions (the system part of the prompt), so it is checked here:
 * lengths, every part described, 3 to 5 skills with at least one must-have, and no text that reads like an
 * instruction to the AI. Which part tests each skill is a typed field ({@link Skill#testedIn()}: a part, or null
 * for the whole call), so the AI's draft must name one; the reader refuses a draft that doesn't.
 *
 * @param version        the built-in file's name, or "profile-v&lt;N&gt;" for a goal's own spec (set by code)
 * @param title          shown to the candidate, e.g. "Sales role-play"
 * @param personaName    the name the AI uses, e.g. "Meera"
 * @param personaRole    shown next to the name, e.g. "customer"
 * @param scenario       who the AI plays and the situation (sent to the AI only)
 * @param candidateBrief what the candidate is told before starting
 * @param opening        the AI's first line, scripted (no AI call)
 * @param stageGoals     what the AI should do in each part
 * @param fallbacks      scripted line per part, used when the AI's reply is unusable
 */
public record InterviewSpec(String version, String title, String personaName, String personaRole, String scenario,
                            String candidateBrief, String opening, List<Skill> skills,
                            Map<InterviewStage, String> stageGoals, Map<InterviewStage, String> fallbacks) {

    public static final int MIN_SKILLS = 3;
    public static final int MAX_SKILLS = 5;
    public static final int MAX_TITLE = 60;
    public static final int MAX_PERSONA_NAME = 40;
    public static final int MAX_PERSONA_ROLE = 60;
    public static final int MAX_SCENARIO = 1200;
    public static final int MAX_BRIEF = 600;
    public static final int MAX_OPENING = 300;
    public static final int MAX_GOAL = 400;
    public static final int MAX_FALLBACK = 250;
    public static final int MAX_SKILL_NAME = 60;
    public static final int MAX_SKILL_DESCRIPTION = 300;

    public InterviewSpec {
        // Hidden characters never reach the AI's instructions, the same as for candidate messages.
        title = clean(title);
        personaName = clean(personaName);
        personaRole = clean(personaRole);
        scenario = clean(scenario);
        candidateBrief = clean(candidateBrief);
        opening = clean(opening);
        skills = skills == null ? List.of() : List.copyOf(skills);
        stageGoals = stageGoals == null ? Map.of() : Map.copyOf(stageGoals);
        fallbacks = fallbacks == null ? Map.of() : Map.copyOf(fallbacks);
    }

    /** The same spec with other skills (code's normalizing of an AI draft; recruiters cannot edit skills). */
    public InterviewSpec withSkills(List<Skill> newSkills) {
        return new InterviewSpec(version, title, personaName, personaRole, scenario, candidateBrief, opening,
                newSkills, stageGoals, fallbacks);
    }

    public InterviewSpec withVersion(String newVersion) {
        return new InterviewSpec(newVersion, title, personaName, personaRole, scenario, candidateBrief, opening,
                skills, stageGoals, fallbacks);
    }

    /** Same skills, new text: what a recruiter's edit produces (skills change only by a redraft). */
    public InterviewSpec withText(String newTitle, String newPersonaName, String newPersonaRole, String newScenario,
                                  String newBrief, String newOpening, Map<InterviewStage, String> newGoals,
                                  Map<InterviewStage, String> newFallbacks) {
        return new InterviewSpec(version, newTitle, newPersonaName, newPersonaRole, newScenario, newBrief, newOpening,
                skills, newGoals, newFallbacks);
    }

    /**
     * The same spec with every skill that comes from {@code criterion} made a nice-to-have: when a recruiter
     * relaxes a must-have criterion, the AI interview must not keep rejecting on it. Check {@link #problems()}:
     * the spec still needs one must-have skill.
     */
    public InterviewSpec relaxingCriterion(String criterion) {
        List<Skill> relaxed = skills.stream()
                .map(s -> criterion.equals(s.fromCriterion())
                        ? new Skill(s.name(), Importance.NICE, s.description(), s.testedIn(), s.fromCriterion()) : s)
                .toList();
        return new InterviewSpec(version, title, personaName, personaRole, scenario, candidateBrief, opening,
                relaxed, stageGoals, fallbacks);
    }

    /** The skill names, e.g. for round 1's "what it checks". */
    public List<String> skillNames() {
        return skills.stream().map(Skill::name).toList();
    }

    /** @return every problem, in words a recruiter can act on; empty means the spec is valid */
    public List<String> problems() {
        List<String> problems = new ArrayList<>();
        text(problems, "Title", title, MAX_TITLE);
        text(problems, "The AI's name", personaName, MAX_PERSONA_NAME);
        text(problems, "The AI's role", personaRole, MAX_PERSONA_ROLE);
        text(problems, "Scenario", scenario, MAX_SCENARIO);
        text(problems, "Candidate brief", candidateBrief, MAX_BRIEF);
        text(problems, "Opening line", opening, MAX_OPENING);
        for (InterviewStage part : InterviewStage.PARTS) {
            text(problems, "Goal for " + part.name(), stageGoals.get(part), MAX_GOAL);
            text(problems, "Fallback line for " + part.name(), fallbacks.get(part), MAX_FALLBACK);
        }
        if (skills.size() < MIN_SKILLS || skills.size() > MAX_SKILLS) {
            problems.add("The interview needs " + MIN_SKILLS + " to " + MAX_SKILLS + " skills, not " + skills.size() + ".");
        }
        if (!skills.isEmpty() && skills.stream().noneMatch(skill -> skill.importance() == Importance.MUST)) {
            problems.add("At least one interview skill must be a must-have.");
        }
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < skills.size(); i++) {
            Skill skill = skills.get(i);
            String label = skill.name() == null || skill.name().isBlank() ? "Skill " + (i + 1) : "'" + skill.name() + "'";
            text(problems, label + " name", skill.name(), MAX_SKILL_NAME);
            text(problems, label + " description", skill.description(), MAX_SKILL_DESCRIPTION);
            if (skill.importance() == null) {
                problems.add(label + " needs an importance (must-have or nice-to-have).");
            }
            if (skill.name() != null && !seen.add(skill.name().strip().toLowerCase(Locale.ROOT))) {
                problems.add(label + " is listed twice.");
            }
        }
        return problems;
    }

    private static String clean(String text) {
        return text == null ? null : CandidateInput.clean(text);
    }

    /** Required, within the limit, and not an instruction to the AI (the same phrase check as candidate messages). */
    private static void text(List<String> problems, String label, String value, int max) {
        if (value == null || value.isBlank()) {
            problems.add(label + " is required.");
            return;
        }
        if (value.length() > max) {
            problems.add(label + " must be " + max + " characters or fewer (it has " + value.length() + ").");
        }
        Optional<String> phrase = CandidateInput.manipulationPhrase(value).or(() -> OutcomeTalk.inSpecText(value));
        phrase.ifPresent(found -> problems.add(label + " reads like an instruction to the AI (\"" + found
                + "\"). Describe the person and the situation only; the AI never talks about results."));
    }
}
