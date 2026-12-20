package com.hireline.core.port;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.goal.Intake;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.JobDescription;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.profile.RoundPlan;

public interface RoleProfileRepository {

    /** Saves a new, unapproved version. */
    RoleProfile insert(long goalId, int version, List<Criterion> criteria, RoundPlan roundPlan,
                       InterviewSpec interviewSpec, String promptVersion, String model);

    Optional<RoleProfile> find(long goalId, int version);

    /** Highest version for the goal, approved or not. */
    Optional<RoleProfile> findLatest(long goalId);

    /** Highest approved version: the bar resumes are judged against. */
    Optional<RoleProfile> findLatestApproved(long goalId);

    /** Latest version of every goal that has one, keyed by goal id (one query, for lists). */
    Map<Long, RoleProfile> findLatestPerGoal();

    /** Only for unapproved versions; approved ones never change. */
    void updateDraft(long profileId, List<Criterion> criteria, RoundPlan roundPlan, InterviewSpec interviewSpec);

    /**
     * Deletes an unapproved version, only while an approved version of the same goal exists (so a goal never loses
     * its live profile). False when it was approved meanwhile, or is gone.
     */
    boolean deleteDraft(long profileId);

    /** A redraft replaces a draft's criteria, round plan and interview spec and records the prompt and model. Drafts only. */
    void replaceDraft(long profileId, List<Criterion> criteria, RoundPlan roundPlan, InterviewSpec interviewSpec,
                      String promptVersion, String model);

    /**
     * Approves the draft, but only if its criteria are still {@code asChecked}: an edit that landed after the
     * rules were checked makes this return false, and nothing is approved.
     */
    boolean approve(long profileId, String approvedBy, List<Criterion> asChecked);

    /** On a draft only (an approved version never changes). */
    void updateJobDescription(long profileId, JobDescription jobDescription);

    /** On a draft only: the questions and answers it was drafted from. */
    void setIntake(long profileId, Intake intake);

    /** Which company document versions the AI drafted this version from (audit; JSON, null when none). */
    void setContextDocs(long profileId, String versionsJson);

    /** The company document versions a profile was drafted from, as saved by {@link #setContextDocs}. */
    java.util.Optional<String> contextDocs(long profileId);
}
