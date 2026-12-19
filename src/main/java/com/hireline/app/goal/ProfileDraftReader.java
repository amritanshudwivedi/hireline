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
import com.hireline.core.profile.ProfileDraft;
import com.hireline.core.profile.ProfileRules;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundOwner;
import com.hireline.core.profile.RoundPlan;

/**
 * Reads the AI's role-profile JSON (shape: prompts/draft-role-profile.v7.md) into an {@link AiProfileDraft}.
 * Tolerates common slips (aliases, "must-have", "8/10"), then applies the same {@link ProfileRules}
 * a recruiter's edit must pass.
 */
class ProfileDraftReader implements OutputReader<AiProfileDraft> {

    private static final Set<String> MUST_WORDS = Set.of("must", "musthave", "required", "mandatory");
    private static final Set<String> WHOLE_CALL = Set.of("wholecall", "throughout", "all", "every", "everypart");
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

        // Normalize before validating (design rule 6): what a CV cannot show is not a resume check. The AI is told
        // so (prompt v7) but may still turn a recruiter correction such as "Fluent Hindi is a must" into one;
        // code takes it out and moves it to the interview's communication skill (see moveToInterview).
        List<Criterion> moved = criteria.stream().filter(c -> NotOnACv.phrase(c.name()).isPresent()).toList();
        criteria.removeAll(moved);
        InterviewSpec spec = moveToInterview(spec(root.get("interview_spec", "interview", "spec")), moved);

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
        // The AI's own line about a criterion code took out would contradict code's line: keep only code's.
        List<String> movedNames = moved.stream().map(c -> c.name().toLowerCase(Locale.ROOT)).toList();
        List<String> assumptions = new ArrayList<>(assumptions(root.get("assumptions")).stream()
                .filter(line -> movedNames.stream().noneMatch(name -> line.toLowerCase(Locale.ROOT).contains(name)))
                .toList());
        moved.forEach(c -> assumptions.add("'" + c.name() + "' is not a resume criterion: a CV cannot show it, so"
                + " the AI interview's communication skill checks it instead."));
        return new AiProfileDraft(draft, assumptions);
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
            skills.add(new Skill(s.text("name", "skill"), importance(s), s.text("description", "what_it_shows"),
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
     * Prompt v7: the interview has at least one interview-only skill, the communication skill, which tests what
     * a CV cannot show (criteria like that were taken out above; skills from them became interview-only).
     * A recruiter's edit is held to the must-have part of the rule by ProfileRules.
     */
    private static List<String> communicationInTheInterview(ProfileDraft draft) {
        List<String> problems = new ArrayList<>();
        long interviewOnly = draft.interviewSpec().skills().stream().filter(s -> s.fromCriterion() == null).count();
        if (interviewOnly == 0) {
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
        throw new InvalidLlmOutputException("importance should be MUST or NICE, got: " + value);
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
