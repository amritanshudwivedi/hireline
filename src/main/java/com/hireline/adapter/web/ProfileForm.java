package com.hireline.adapter.web;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.format.annotation.DateTimeFormat;

import com.hireline.core.goal.HiringGoal;
import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.interview.InterviewStage;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.Importance;
import com.hireline.core.profile.JobDescription;
import com.hireline.core.profile.ProfileDraft;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundOwner;
import com.hireline.core.profile.RoundPlan;

/** HTML form backing object for editing a draft profile. Mutable because Spring binds into it. */
public class ProfileForm {

    private String role;
    private Integer targetHires;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate deadline;
    private List<CriterionRow> criteria = new ArrayList<>();
    /** Row 0 is round 1, the AI interview: only its name is editable. Later rows are human rounds. */
    private List<RoundRow> rounds = new ArrayList<>();
    /** The AI interview's text; null when the draft has no spec of its own. Skills are not on the form. */
    private SpecText spec;
    /** The job description: a summary, and two lists typed one line each. */
    private String jdSummary;
    private String jdResponsibilities;
    private String jdLookingFor;

    /** @param plan the draft's round plan, or the default when it has none yet */
    static ProfileForm from(HiringGoal goal, RoleProfile profile, RoundPlan plan) {
        ProfileForm form = new ProfileForm();
        form.role = goal.role();
        form.targetHires = goal.targetHires();
        form.deadline = goal.deadline();
        profile.criteria().forEach(c -> form.criteria.add(CriterionRow.from(c)));
        plan.rounds().forEach(r -> form.rounds.add(RoundRow.from(r)));
        form.spec = profile.interviewSpec() == null ? null : SpecText.from(profile.interviewSpec());
        if (profile.jobDescription() != null) {
            form.jdSummary = profile.jobDescription().summary();
            form.jdResponsibilities = String.join("\n", profile.jobDescription().responsibilities());
            form.jdLookingFor = String.join("\n", profile.jobDescription().lookingFor());
        }
        return form;
    }

    /** Null when all three boxes are empty: a draft from before the AI intake, with no job description. */
    JobDescription jobDescription() {
        if (blank(jdSummary) && blank(jdResponsibilities) && blank(jdLookingFor)) {
            return null;
        }
        return new JobDescription(jdSummary, splitLines(jdResponsibilities), splitLines(jdLookingFor));
    }

    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }

    private static List<String> splitLines(String text) {
        return text == null ? List.of() : List.of(text.split("\\R"));
    }

    /**
     * Completely empty rows are skipped (an added row left untouched, or the gap a removed row
     * leaves in the indexes). A row with anything in it is kept, so ProfileRules can say what's missing.
     */
    ProfileDraft toDraft() {
        List<Criterion> kept = criteria.stream()
                .filter(row -> row != null && !row.isEmpty())
                .map(CriterionRow::toCriterion)
                .toList();
        return new ProfileDraft(role, targetHires, deadline, kept, roundPlan(), spec == null ? null : spec.toSpec());
    }

    /** Round 1 is always the AI interview (its row cannot be removed); the rest are run by people. */
    private RoundPlan roundPlan() {
        List<Round> kept = new ArrayList<>();
        for (int i = 0; i < rounds.size(); i++) {
            RoundRow row = rounds.get(i);
            if (i == 0) {
                kept.add(new Round(row == null ? "" : row.name, RoundOwner.AI, null, ""));
            } else if (row != null && !row.isEmpty()) {
                kept.add(new Round(row.name, RoundOwner.HUMAN, row.ownerRole, row.checks));
            }
        }
        return new RoundPlan(kept);
    }

    /** Before showing the form again after an error, so no empty rows appear. */
    void removeEmptyRows() {
        criteria.removeIf(row -> row == null || row.isEmpty());
        for (int i = rounds.size() - 1; i > 0; i--) {
            if (rounds.get(i) == null || rounds.get(i).isEmpty()) {
                rounds.remove(i);
            }
        }
    }

    /** The spec's editable text, one field per line of the page; goals and fallbacks keyed by part name. */
    public static class SpecText {
        private String title;
        private String personaName;
        private String personaRole;
        private String scenario;
        private String candidateBrief;
        private String opening;
        private Map<String, String> goals = new LinkedHashMap<>();
        private Map<String, String> fallbacks = new LinkedHashMap<>();

        static SpecText from(InterviewSpec spec) {
            SpecText text = new SpecText();
            text.title = spec.title();
            text.personaName = spec.personaName();
            text.personaRole = spec.personaRole();
            text.scenario = spec.scenario();
            text.candidateBrief = spec.candidateBrief();
            text.opening = spec.opening();
            for (InterviewStage part : InterviewStage.PARTS) {
                text.goals.put(part.name(), spec.stageGoals().get(part));
                text.fallbacks.put(part.name(), spec.fallbacks().get(part));
            }
            return text;
        }

        /** Text only: the use case keeps the draft's own skills. */
        InterviewSpec toSpec() {
            Map<InterviewStage, String> goalMap = new EnumMap<>(InterviewStage.class);
            Map<InterviewStage, String> fallbackMap = new EnumMap<>(InterviewStage.class);
            for (InterviewStage part : InterviewStage.PARTS) {
                if (goals.get(part.name()) != null) {
                    goalMap.put(part, goals.get(part.name()));
                }
                if (fallbacks.get(part.name()) != null) {
                    fallbackMap.put(part, fallbacks.get(part.name()));
                }
            }
            return new InterviewSpec(null, title, personaName, personaRole, scenario, candidateBrief, opening,
                    List.of(), goalMap, fallbackMap);
        }

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getPersonaName() { return personaName; }
        public void setPersonaName(String personaName) { this.personaName = personaName; }
        public String getPersonaRole() { return personaRole; }
        public void setPersonaRole(String personaRole) { this.personaRole = personaRole; }
        public String getScenario() { return scenario; }
        public void setScenario(String scenario) { this.scenario = scenario; }
        public String getCandidateBrief() { return candidateBrief; }
        public void setCandidateBrief(String candidateBrief) { this.candidateBrief = candidateBrief; }
        public String getOpening() { return opening; }
        public void setOpening(String opening) { this.opening = opening; }
        public Map<String, String> getGoals() { return goals; }
        public void setGoals(Map<String, String> goals) { this.goals = goals; }
        public Map<String, String> getFallbacks() { return fallbacks; }
        public void setFallbacks(Map<String, String> fallbacks) { this.fallbacks = fallbacks; }
    }

    public static class RoundRow {
        private String name;
        private String ownerRole;
        private String checks;

        static RoundRow from(Round round) {
            RoundRow row = new RoundRow();
            row.name = round.name();
            row.ownerRole = round.ownerRole();
            row.checks = round.checks();
            return row;
        }

        boolean isEmpty() {
            return CriterionRow.isBlank(name) && CriterionRow.isBlank(ownerRole) && CriterionRow.isBlank(checks);
        }

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getOwnerRole() { return ownerRole; }
        public void setOwnerRole(String ownerRole) { this.ownerRole = ownerRole; }
        public String getChecks() { return checks; }
        public void setChecks(String checks) { this.checks = checks; }
    }

    public static class CriterionRow {
        private String name;
        private Importance importance = Importance.NICE;
        private Integer weight;
        private String reason;

        static CriterionRow from(Criterion c) {
            CriterionRow row = new CriterionRow();
            row.name = c.name();
            row.importance = c.importance();
            row.weight = c.weight();
            row.reason = c.reason();
            return row;
        }

        boolean isEmpty() {
            return isBlank(name) && weight == null && isBlank(reason);
        }

        static boolean isBlank(String s) {
            return s == null || s.isBlank();
        }

        Criterion toCriterion() {
            // A missing weight becomes 0, which ProfileRules reports as out of range.
            return new Criterion(name, importance == null ? Importance.NICE : importance,
                    weight == null ? 0 : weight, reason);
        }

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public Importance getImportance() { return importance; }
        public void setImportance(Importance importance) { this.importance = importance; }
        public Integer getWeight() { return weight; }
        public void setWeight(Integer weight) { this.weight = weight; }
        public String getReason() { return reason; }
        public void setReason(String reason) { this.reason = reason; }
    }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public Integer getTargetHires() { return targetHires; }
    public void setTargetHires(Integer targetHires) { this.targetHires = targetHires; }
    public LocalDate getDeadline() { return deadline; }
    public void setDeadline(LocalDate deadline) { this.deadline = deadline; }
    public List<CriterionRow> getCriteria() { return criteria; }
    public List<RoundRow> getRounds() { return rounds; }
    public void setRounds(List<RoundRow> rounds) { this.rounds = rounds; }
    public void setCriteria(List<CriterionRow> criteria) { this.criteria = criteria; }
    public String getJdSummary() { return jdSummary; }
    public void setJdSummary(String jdSummary) { this.jdSummary = jdSummary; }
    public String getJdResponsibilities() { return jdResponsibilities; }
    public void setJdResponsibilities(String jdResponsibilities) { this.jdResponsibilities = jdResponsibilities; }
    public String getJdLookingFor() { return jdLookingFor; }
    public void setJdLookingFor(String jdLookingFor) { this.jdLookingFor = jdLookingFor; }
    public SpecText getSpec() { return spec; }
    public void setSpec(SpecText spec) { this.spec = spec; }
}
