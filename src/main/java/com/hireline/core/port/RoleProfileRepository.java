package com.hireline.core.port;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.profile.Criterion;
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

    /** A redraft replaces a draft's criteria, round plan and interview spec and records the prompt and model. Drafts only. */
    void replaceDraft(long profileId, List<Criterion> criteria, RoundPlan roundPlan, InterviewSpec interviewSpec,
                      String promptVersion, String model);

    /**
     * Approves the draft, but only if its criteria are still {@code asChecked}: an edit that landed after the
     * rules were checked makes this return false, and nothing is approved.
     */
    boolean approve(long profileId, String approvedBy, List<Criterion> asChecked);
}
