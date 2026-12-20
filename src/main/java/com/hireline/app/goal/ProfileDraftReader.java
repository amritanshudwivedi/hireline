package com.hireline.app.goal;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.app.llm.LenientJson;
import com.hireline.app.llm.StructuredLlmCall.OutputReader;
import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.interview.InterviewStage;
import com.hireline.core.interview.Skill;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.Importance;
import com.hireline.core.profile.NotOnACv;
import com.hireline.core.profile.JobDescription;
import com.hireline.core.profile.ProfileDraft;
import com.hireline.core.profile.ProfileRules;
import com.hireline.core.profile.ProtectedTrait;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundOwner;
import com.hireline.core.profile.RoundPlan;

/**
 * Reads the AI's role-profile JSON (shape: prompts/draft-role-profile.v8.md) into an {@link AiProfileDraft}.
 * Tolerates common slips (aliases, "must-have", "8/10"), then applies the same {@link ProfileRules}
 * a recruiter's edit must pass.
 */
class ProfileDraftReader implements OutputReader<AiProfileDraft> {

    private static final Set<String> MUST_WORDS = Set.of("must", "musthave", "required", "mandatory");
    private static final Set<String> WHOLE_CALL = Set.of("wholecall", "throughout", "all", "every", "everypart");
    private static final Set<String> CRITICAL_WORDS = Set.of("critical", "criticaltohire");
    private static final Set<String> NICE_WORDS = Set.of("nice", "nicetohave", "preferred", "optional", "bonus");

    /** Rounds the recruiter asked for; null to accept any valid count. */
    private final Integer plannedRounds;

    ProfileDraftReader() {
        this(null);
    }

    ProfileDraftReader(Integer plannedRounds) {
        this.plannedRounds = plannedRounds;
    }

    @Override
    public AiProfileDraft read(JsonNode output) {
        LenientJson root = LenientJson.of(output);

        JsonNode list = root.get("criteria", "requirements");
        if (list == null || !list.isArray()) {
            throw new InvalidLlmOutputException("missing 'criteria' list");
        }
        List<Criterion> criteria = new ArrayList<>();
        for (JsonNode item : list) {
            LenientJson c = LenientJson.of(item);
            Integer weight = c.integer("weight", "score");
            criteria.add(new Criterion(
                    c.text("name", "criterion", "skill"),
                    importance(c),
                    weight == null ? 0 : weight,
                    c.text("reason", "why", "rationale")));
        }

        // Normalize before validating (design rule 6): what a CV cannot show is not a resume check (prompt v8).
        // A must-have like that becomes critical-to-hire (an interview round checks it); a nice-to-have like that
        // is taken out and added to the interview's communication skill (see moveToInterview). Critical-to-hire
        // for something a CV can show becomes a must-have.
        List<String> notes = new ArrayList<>();
        List<String> relabelled = new ArrayList<>();
        // Who a person is (gender, age, religion, …) is never a requirement: left out, and the assumptions say so.
        Set<String> leftOut = new HashSet<>();
        criteria.removeIf(c -> ProtectedTrait.phrase(c.name()).map(phrase -> {
            leftOut.add(c.name().strip().toLowerCase(Locale.ROOT));
            return notes.add("Left out '" + c.name() + "': it is about who a person is (\"" + phrase
                    + "\"), which cannot be a hiring requirement.");
        }).orElse(false));
        for (int i = 0; i < criteria.size(); i++) {
            Criterion c = criteria.get(i);
            boolean notOnACv = NotOnACv.phrase(c.name()).isPresent();
            Importance fixed = c.importance() == Importance.MUST && notOnACv ? Importance.CRITICAL
                    : c.importance() == Importance.CRITICAL && !notOnACv ? Importance.MUST : null;
            // Critical-to-hire is not scored, so the AI may leave out its weight; any value in range will do.
            int weight = (fixed == Importance.CRITICAL || fixed == null && c.importance() == Importance.CRITICAL)
                    && (c.weight() < ProfileRules.MIN_WEIGHT || c.weight() > ProfileRules.MAX_WEIGHT)
                    ? ProfileRules.MIN_WEIGHT : c.weight();
            if (weight != c.weight() && fixed == null) {
                criteria.set(i, new Criterion(c.name(), c.importance(), weight, c.reason()));
            }
            if (fixed != null) {
                criteria.set(i, new Criterion(c.name(), fixed, weight, c.reason()));
                relabelled.add(c.name().toLowerCase(Locale.ROOT));
                notes.add(fixed == Importance.CRITICAL
                        ? "'" + c.name() + "' is critical-to-hire: a CV cannot prove it, so an interview round checks"
                                + " it and the resume score leaves it out."
                        : "'" + c.name() + "' is a must-have: a CV can show it, so the resume is checked for it.");
            }
        }
        List<Criterion> moved = criteria.stream()
                .filter(c -> c.importance() == Importance.NICE && NotOnACv.phrase(c.name()).isPresent()).toList();
        criteria.removeAll(moved);
        InterviewSpec asDrafted = withoutSkillsFrom(spec(root.get("interview_spec", "interview", "spec")), leftOut);
        InterviewSpec spec = tieCriticalToTheInterview(moveToInterview(asDrafted, moved), asDrafted, criteria);

        ProfileDraft draft = new ProfileDraft(
                root.text("role", "job_title", "title"),
                root.integer("target_hires", "headcount", "hires"),
                date(root.text("deadline", "due_date")),
                criteria,
                roundPlan(root.get("round_plan", "rounds", "interview_rounds")),
                spec);

        List<String> problems = new ArrayList<>(ProfileRules.check(draft));
        problems.addAll(skillsFromCriteria(draft));
        problems.addAll(communicationInTheInterview(draft));
        if (plannedRounds != null && draft.roundPlan().size() != plannedRounds) {
            problems.add("The recruiter asked for " + plannedRounds + " rounds, got " + draft.roundPlan().size() + ".");
        }
        if (!problems.isEmpty()) {
            throw new InvalidLlmOutputException(String.join(" ", problems));
        }
        // The AI's own line about a criterion code changed would contradict code's line: keep only code's.
        List<String> movedNames = new ArrayList<>(relabelled);
        moved.forEach(c -> movedNames.add(c.name().toLowerCase(Locale.ROOT)));
        List<String> assumptions = new ArrayList<>(assumptions(root.get("assumptions")).stream()
                .filter(line -> movedNames.stream().noneMatch(name -> line.toLowerCase(Locale.ROOT).contains(name)))
                .toList());
        assumptions.addAll(notes);
        moved.forEach(c -> assumptions.add("'" + c.name() + "' is not a resume criterion: a CV cannot show it, so"
                + " the AI interview's communication skill checks it instead."));
        JobDescription jd = jobDescription(root.get("job_description", "jd", "job"));
        if (jd != null && !jd.problems().isEmpty()) {
            assumptions.add("The AI's job description did not pass the checks (" + String.join(" ", jd.problems())
                    + "), so the draft has none: write one in the draft form before approving.");
            jd = null;
        }
        return new AiProfileDraft(draft, assumptions, jd);
    }

    /**
     * Optional: the profile is what matters, so a job description never fails the draft. Small slips are
     * normalized (a plain string is the summary; lists are cut to the most lines allowed); what still fails the
     * checks is dropped by the caller, with an assumption saying so.
     */
    static JobDescription jobDescription(JsonNode node) {
        if (node == null || node.isNull() || (node.isObject() && node.isEmpty())) {
            return null;
        }
        if (node.isTextual()) {
            return new JobDescription(node.asText(), List.of(), List.of());
        }
        LenientJson jd = LenientJson.of(node);
        return new JobDescription(jd.text("summary", "about"),
                lines(jd.get("responsibilities", "what_you_will_do")), lines(jd.get("looking_for", "requirements")));
    }

    private static List<String> lines(JsonNode list) {
        if (list == null || !list.isArray()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        list.forEach(item -> {
            if (lines.size() < JobDescription.MAX_LINES && !item.asText().isBlank()) {
                lines.add(item.asText());
            }
        });
        return lines;
    }

    /** Required. Round 1's "checks" may be blank: code writes it from the interview rubric. */
    private static RoundPlan roundPlan(JsonNode list) {
        if (list == null || !list.isArray()) {
            throw new InvalidLlmOutputException("missing 'round_plan' list");
        }
        List<Round> rounds = new ArrayList<>();
        for (JsonNode item : list) {
            LenientJson r = LenientJson.of(item);
            rounds.add(new Round(r.text("name", "round", "title"), owner(r.text("owner", "run_by", "type")),
                    r.text("owner_role", "interviewer_role", "role"), r.text("checks", "what_it_checks", "focus")));
        }
        return new RoundPlan(rounds);
    }

    /**
     * Required. Code owns the skeleton: the spec only describes the four parts after the opening.
     * Every skill must say where it shows ("whole_call" is allowed): a missing or unknown part is refused.
     */
    private static InterviewSpec spec(JsonNode node) {
        if (node == null || !node.isObject()) {
            throw new InvalidLlmOutputException("missing 'interview_spec' object");
        }
        LenientJson spec = LenientJson.of(node);
        Map<InterviewStage, String> goals = new EnumMap<>(InterviewStage.class);
        Map<InterviewStage, String> fallbacks = new EnumMap<>(InterviewStage.class);
        JsonNode parts = spec.get("parts", "stages");
        if (parts == null || !parts.isObject()) {
            throw new InvalidLlmOutputException("missing 'interview_spec.parts'");
        }
        parts.fields().forEachRemaining(entry -> {
            InterviewStage part = part(entry.getKey());
            if (part == null || part == InterviewStage.OPENING) {
                throw new InvalidLlmOutputException("unknown interview part: " + entry.getKey());
            }
            LenientJson p = LenientJson.of(entry.getValue());
            putIfPresent(goals, part, p.text("goal", "what_happens"));
            putIfPresent(fallbacks, part, p.text("fallback", "fallback_line"));
        });
        JsonNode list = spec.get("skills");
        if (list == null || !list.isArray()) {
            throw new InvalidLlmOutputException("missing 'interview_spec.skills' list");
        }
        List<Skill> skills = new ArrayList<>();
        for (JsonNode item : list) {
            LenientJson s = LenientJson.of(item);
            String testedIn = s.text("tested_in", "part", "stage");
            if (testedIn == null || testedIn.isBlank()) {
                throw new InvalidLlmOutputException("skill '" + s.text("name") + "' does not say where it is tested");
            }
            boolean wholeCall = WHOLE_CALL.contains(LenientJson.normalizeKey(testedIn));
            InterviewStage part = wholeCall ? null : part(testedIn);
            if (!wholeCall && part == null) {
                throw new InvalidLlmOutputException("unknown part for skill '" + s.text("name") + "': " + testedIn);
            }
            // A skill is MUST or NICE; "critical" on a skill means a must-have skill.
            Importance importance = importance(s);
            skills.add(new Skill(s.text("name", "skill"), importance == Importance.CRITICAL ? Importance.MUST : importance, s.text("description", "what_it_shows"),
                    part, fromCriterion(s.text("from_criterion", "criterion"))));
        }
        return new InterviewSpec(null, spec.text("title"), spec.text("persona_name", "name"),
                spec.text("persona_role", "role"), spec.text("scenario", "situation"),
                spec.text("candidate_brief", "brief"), spec.text("opening", "opening_line"), skills, goals, fallbacks);
    }

    /**
     * "interview_only", said explicitly, marks the communication skill, which no resume criterion stands behind.
     * Stored as null. A missing or blank value stays blank, so the criterion check below reports it.
     */
    private static String fromCriterion(String text) {
        if (text != null && LenientJson.normalizeKey(text).equals("interviewonly")) {
            return null;
        }
        return text == null ? "" : text;
    }

    /**
     * Skills the AI took from a criterion code removed become interview-only, and the removed requirements are
     * added to the communication skill's description, so the interview really listens for them.
     */
    /**
     * The interview skills drawn from a criterion that was left out go with it while enough skills remain; otherwise
     * they stay as interview-only skills (no criterion), so the draft is never failed for it.
     */
    private static InterviewSpec withoutSkillsFrom(InterviewSpec spec, Set<String> leftOut) {
        if (leftOut.isEmpty()) {
            return spec;
        }
        java.util.function.Predicate<Skill> orphan = skill -> skill.fromCriterion() != null
                && leftOut.contains(skill.fromCriterion().strip().toLowerCase(Locale.ROOT));
        List<Skill> kept = spec.skills().stream().filter(orphan.negate()).toList();
        if (kept.size() == spec.skills().size()) {
            return spec;
        }
        return spec.withSkills(kept.size() >= InterviewSpec.MIN_SKILLS ? kept : spec.skills().stream()
                .map(skill -> orphan.test(skill)
                        ? new Skill(skill.name(), skill.importance(), skill.description(), skill.testedIn(), null)
                        : skill)
                .toList());
    }

    private static InterviewSpec moveToInterview(InterviewSpec spec, List<Criterion> moved) {
        if (moved.isEmpty()) {
            return spec;
        }
        Set<String> movedNames = new HashSet<>();
        moved.forEach(c -> movedNames.add(c.name().strip().toLowerCase(Locale.ROOT)));
        String also = " Also listens for: " + String.join("; ", moved.stream().map(Criterion::name).toList()) + ".";
        List<Skill> skills = new ArrayList<>();
        for (Skill skill : spec.skills()) {
            String from = skill.fromCriterion();
            boolean wasMoved = from != null && movedNames.contains(from.strip().toLowerCase(Locale.ROOT));
            skills.add(wasMoved ? new Skill(skill.name(), skill.importance(), skill.description(), skill.testedIn(), null)
                    : skill);
        }
        // The AI's own communication skill (interview_only from the start) gets the note; else the first moved one.
        int target = -1;
        for (int i = 0; i < skills.size() && target < 0; i++) {
            if (spec.skills().get(i).fromCriterion() == null) {
                target = i;
            }
        }
        for (int i = 0; i < skills.size() && target < 0; i++) {
            if (skills.get(i).fromCriterion() == null) {
                target = i;
            }
        }
        if (target >= 0) {
            Skill s = skills.get(target);
            String description = s.description() == null ? "" : s.description();
            int room = InterviewSpec.MAX_SKILL_DESCRIPTION - also.length();
            if (description.length() > room) {
                description = description.substring(0, Math.max(0, room)).strip();
            }
            skills.set(target, new Skill(s.name(), s.importance(), description + also, s.testedIn(), null));
        }
        return spec.withSkills(skills);
    }

    /**
     * A skill from a critical-to-hire criterion is a must-have skill: the interview checks what the profile says
     * is critical. If no skill comes from one yet, the AI's own interview-only communication skill is pointed at
     * the first such criterion, so the AI interview (round 1) checks it; any others are left to the first human
     * round (CriticalToHire).
     */
    private static InterviewSpec tieCriticalToTheInterview(InterviewSpec spec, InterviewSpec asDrafted,
                                                           List<Criterion> criteria) {
        Set<String> critical = new HashSet<>();
        criteria.stream().filter(c -> c.importance() == Importance.CRITICAL)
                .forEach(c -> critical.add(c.name().strip().toLowerCase(Locale.ROOT)));
        if (critical.isEmpty()) {
            return spec;
        }
        List<Skill> skills = new ArrayList<>(spec.skills());
        Set<String> tied = new HashSet<>();
        for (int i = 0; i < skills.size(); i++) {
            Skill s = skills.get(i);
            String from = s.fromCriterion() == null ? null : s.fromCriterion().strip().toLowerCase(Locale.ROOT);
            if (from != null && critical.contains(from)) {
                tied.add(from);
                skills.set(i, new Skill(s.name(), Importance.MUST, s.description(), s.testedIn(), s.fromCriterion()));
            }
        }
        if (tied.isEmpty()) {
            String first = criteria.stream().filter(c -> c.importance() == Importance.CRITICAL).findFirst()
                    .orElseThrow().name();
            int target = -1; // the AI's communication skill; else one code made interview-only
            for (int i = 0; i < skills.size() && target < 0; i++) {
                if (asDrafted.skills().get(i).fromCriterion() == null) {
                    target = i;
                }
            }
            for (int i = 0; i < skills.size() && target < 0; i++) {
                if (skills.get(i).fromCriterion() == null) {
                    target = i;
                }
            }
            if (target >= 0) {
                Skill s = skills.get(target);
                skills.set(target, new Skill(s.name(), Importance.MUST, s.description(), s.testedIn(), first));
            }
        }
        return spec.withSkills(skills);
    }

    /**
     * Prompt v8: the interview has a communication skill, interview-only or from a critical-to-hire criterion,
     * which tests what a CV cannot show.
     * A recruiter's edit is held to the must-have part of the rule by ProfileRules.
     */
    private static List<String> communicationInTheInterview(ProfileDraft draft) {
        List<String> problems = new ArrayList<>();
        Set<String> critical = new HashSet<>();
        draft.criteria().stream().filter(c -> c.importance() == Importance.CRITICAL)
                .forEach(c -> critical.add(c.name().strip().toLowerCase(Locale.ROOT)));
        long communication = draft.interviewSpec().skills().stream().filter(s -> s.fromCriterion() == null
                || critical.contains(s.fromCriterion().strip().toLowerCase(Locale.ROOT))).count();
        if (communication == 0) {
            problems.add("the interview needs a skill marked interview_only, for spoken or written communication.");
        }
        return problems;
    }

    /**
     * The AI must take each interview skill from a criterion it drafted, or mark it interview-only. Only the AI's draft is held to this:
     * a recruiter may later rename a criterion, and skills cannot be edited on the page.
     */
    private static List<String> skillsFromCriteria(ProfileDraft draft) {
        Set<String> criteria = new HashSet<>();
        draft.criteria().forEach(c -> criteria.add(c.name().strip().toLowerCase(Locale.ROOT)));
        List<String> problems = new ArrayList<>();
        for (Skill skill : draft.interviewSpec().skills()) {
            String from = skill.fromCriterion();
            if (from != null && !criteria.contains(from.strip().toLowerCase(Locale.ROOT))) { // null: interview_only
                problems.add("interview skill '" + skill.name() + "' must name the criterion it comes from, got: " + from);
            }
        }
        return problems;
    }

    /** A missing goal or fallback is left out, so the spec's rules report it by name. */
    private static void putIfPresent(Map<InterviewStage, String> map, InterviewStage part, String text) {
        if (text != null) {
            map.put(part, text);
        }
    }

    /** "challenge_1", "Challenge 1", "challenge-1" and the pre-5c names all read; anything else is null. */
    private static InterviewStage part(String name) {
        try {
            return InterviewStage.of(name.strip().replaceAll("(?i)^challenge[\\s_-]*(\\d)$", "CHALLENGE_$1"));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static RoundOwner owner(String value) {
        String word = value == null ? "" : LenientJson.normalizeKey(value);
        return switch (word) {
            case "ai", "aiinterview", "bot" -> RoundOwner.AI;
            case "human", "person", "people", "interviewer", "panel" -> RoundOwner.HUMAN;
            default -> throw new InvalidLlmOutputException("round owner should be AI or HUMAN, got: " + value);
        };
    }

    /** Optional: a missing list means the AI assumed nothing. Blank entries are dropped. */
    private static List<String> assumptions(JsonNode list) {
        if (list == null) {
            return List.of();
        }
        if (!list.isArray()) {
            throw new InvalidLlmOutputException("'assumptions' should be a list of sentences");
        }
        List<String> result = new ArrayList<>();
        for (JsonNode item : list) {
            if (!item.isTextual()) {
                throw new InvalidLlmOutputException("each assumption should be a sentence, got: " + item);
            }
            if (!item.asText().isBlank()) {
                result.add(item.asText().strip());
            }
        }
        return result;
    }

    private static Importance importance(LenientJson c) {
        JsonNode flag = c.get("must_have", "is_must");
        if (flag != null && flag.isBoolean()) {
            return flag.asBoolean() ? Importance.MUST : Importance.NICE;
        }
        String value = c.text("importance", "type", "priority");
        String word = value == null ? "" : LenientJson.normalizeKey(value);
        if (MUST_WORDS.contains(word)) {
            return Importance.MUST;
        }
        if (NICE_WORDS.contains(word)) {
            return Importance.NICE;
        }
        if (CRITICAL_WORDS.contains(word)) {
            return Importance.CRITICAL;
        }
        throw new InvalidLlmOutputException("importance should be MUST, NICE or CRITICAL, got: " + value);
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            // "2027-03-31" or a timestamp starting with it
            return LocalDate.parse(value.length() > 10 ? value.substring(0, 10) : value);
        } catch (DateTimeParseException e) {
            throw new InvalidLlmOutputException("deadline should be YYYY-MM-DD, got: " + value);
        }
    }
}
