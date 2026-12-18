package com.hireline.app.goal;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.app.llm.LenientJson;
import com.hireline.app.llm.StructuredLlmCall.OutputReader;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.Importance;
import com.hireline.core.profile.ProfileDraft;
import com.hireline.core.profile.ProfileRules;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundOwner;
import com.hireline.core.profile.RoundPlan;

/**
 * Reads the AI's role-profile JSON (shape: prompts/draft-role-profile.v4.md) into an {@link AiProfileDraft}.
 * Tolerates common slips (aliases, "must-have", "8/10"), then applies the same {@link ProfileRules}
 * a recruiter's edit must pass.
 */
class ProfileDraftReader implements OutputReader<AiProfileDraft> {

    private static final Set<String> MUST_WORDS = Set.of("must", "musthave", "required", "mandatory");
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

        ProfileDraft draft = new ProfileDraft(
                root.text("role", "job_title", "title"),
                root.integer("target_hires", "headcount", "hires"),
                date(root.text("deadline", "due_date")),
                criteria,
                roundPlan(root.get("round_plan", "rounds", "interview_rounds")));

        List<String> problems = new ArrayList<>(ProfileRules.check(draft));
        if (plannedRounds != null && draft.roundPlan().size() != plannedRounds) {
            problems.add("The recruiter asked for " + plannedRounds + " rounds, got " + draft.roundPlan().size() + ".");
        }
        if (!problems.isEmpty()) {
            throw new InvalidLlmOutputException(String.join(" ", problems));
        }
        return new AiProfileDraft(draft, assumptions(root.get("assumptions")));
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
