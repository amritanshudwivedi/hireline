package com.hireline.core.profile;

import static com.hireline.core.profile.Importance.MUST;
import static com.hireline.core.profile.Importance.NICE;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class ProfileRulesTest {

    private static final Criterion B2B = new Criterion("B2B sales", MUST, 8, "core of the job");
    private static final Criterion CRM = new Criterion("CRM tools", NICE, 4, "");

    @Test
    void acceptsAValidProfile() {
        assertThat(ProfileRules.check(new ProfileDraft("SDR", 20, null, List.of(B2B, CRM), DefaultRoundPlan.PLAN))).isEmpty();
    }

    @Test
    void requiresRoleTargetAndCriteria() {
        assertThat(ProfileRules.check(new ProfileDraft(" ", 0, null, List.of(), DefaultRoundPlan.PLAN)))
                .containsExactly("Role is required.", "Target hires must be at least 1.", "Add at least one criterion.");
    }

    /** A recruiter may keep spoken English as a nice-to-have, never as a resume must-have. */
    @Test
    void spokenEnglishCannotBeAResumeMustHave() {
        Criterion english = new Criterion("Clear spoken and written English", MUST, 7, "");
        assertThat(ProfileRules.check(new ProfileDraft("SDR", 20, null, List.of(B2B, english), DefaultRoundPlan.PLAN)))
                .singleElement().asString()
                .startsWith("'Clear spoken and written English' cannot be a resume must-have: a CV cannot show it")
                .endsWith("Mark it critical-to-hire: an interview round checks it instead.");
        // Critical-to-hire is the right place for it, and only for what a CV cannot show.
        Criterion critical = new Criterion("Clear spoken and written English", Importance.CRITICAL, 7, "");
        assertThat(ProfileRules.check(new ProfileDraft("SDR", 20, null, List.of(B2B, critical), DefaultRoundPlan.PLAN)))
                .isEmpty();
        assertThat(ProfileRules.check(new ProfileDraft("SDR", 20, null,
                List.of(B2B, new Criterion("CRM tools", Importance.CRITICAL, 4, "")), DefaultRoundPlan.PLAN)))
                .singleElement().asString().startsWith("'CRM tools' is something a CV can show");
        // A critical-to-hire item is not a must-have: a profile still needs one real one.
        assertThat(ProfileRules.check(new ProfileDraft("SDR", 20, null, List.of(critical), DefaultRoundPlan.PLAN)))
                .containsExactly("At least one criterion must be a must-have.");
        // Code review: real resume criteria that only share a word must pass.
        for (String name : List.of("Energy sector sales", "Unified communications (UC) sales",
                "Selling to English-speaking markets", "Fluent in SQL and Excel", "Energy and utilities sales")) {
            assertThat(ProfileRules.check(new ProfileDraft("SDR", 20, null, List.of(B2B,
                    new Criterion(name, MUST, 5, "")), DefaultRoundPlan.PLAN))).as(name).isEmpty();
        }
        // The common ways of writing it are all caught.
        for (String name : List.of("English", "Excellent English", "Communication", "Proficiency in English",
                "Bilingual Hindi/English", "Native Hindi speaker", "Good communication skills",
                "Confident on the phone", "Positive attitude", "High energy", "Enthusiastic")) {
            assertThat(ProfileRules.check(new ProfileDraft("SDR", 20, null, List.of(B2B,
                    new Criterion(name, MUST, 5, "")), DefaultRoundPlan.PLAN))).as(name).hasSize(1);
        }
        // Any language: a CV only claims fluency.
        assertThat(ProfileRules.check(new ProfileDraft("SDR", 20, null, List.of(B2B,
                new Criterion("Fluent Hindi", MUST, 7, "")), DefaultRoundPlan.PLAN))).hasSize(1);
        Criterion asNice = new Criterion("Clear spoken and written English", NICE, 7, "");
        assertThat(ProfileRules.check(new ProfileDraft("SDR", 20, null, List.of(B2B, asNice), DefaultRoundPlan.PLAN)))
                .isEmpty();
    }

    @Test
    void requiresAtLeastOneMustHave() {
        assertThat(ProfileRules.check(new ProfileDraft("SDR", 20, null, List.of(CRM), DefaultRoundPlan.PLAN)))
                .containsExactly("At least one criterion must be a must-have.");
    }

    @Test
    void checksEachCriterion() {
        var problems = ProfileRules.check(new ProfileDraft("SDR", 20, null, List.of(
                B2B,
                new Criterion("", NICE, 5, ""),
                new Criterion("Cold calling", NICE, 11, ""),
                new Criterion("b2b SALES", NICE, 3, "")), DefaultRoundPlan.PLAN));

        assertThat(problems).containsExactly(
                "Criterion 2 needs a name.",
                "'Cold calling': weight must be between 1 and 10.",
                "'b2b SALES' is listed twice.");
    }
}
