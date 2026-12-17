package com.hireline.adapter.web;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;

import com.hireline.core.goal.HiringGoal;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.Importance;
import com.hireline.core.profile.ProfileDraft;
import com.hireline.core.profile.RoleProfile;

/** HTML form backing object for editing a draft profile. Mutable because Spring binds into it. */
public class ProfileForm {

    private String role;
    private Integer targetHires;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate deadline;
    private List<CriterionRow> criteria = new ArrayList<>();

    static ProfileForm from(HiringGoal goal, RoleProfile profile) {
        ProfileForm form = new ProfileForm();
        form.role = goal.role();
        form.targetHires = goal.targetHires();
        form.deadline = goal.deadline();
        profile.criteria().forEach(c -> form.criteria.add(CriterionRow.from(c)));
        return form;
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
        return new ProfileDraft(role, targetHires, deadline, kept);
    }

    /** Before showing the form again after an error, so no empty rows appear. */
    void removeEmptyRows() {
        criteria.removeIf(row -> row == null || row.isEmpty());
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

        private static boolean isBlank(String s) {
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
    public void setCriteria(List<CriterionRow> criteria) { this.criteria = criteria; }
}
