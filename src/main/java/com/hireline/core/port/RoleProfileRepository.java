package com.hireline.core.port;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.RoleProfile;

public interface RoleProfileRepository {

    /** Saves a new, unapproved version. */
    RoleProfile insert(long goalId, int version, List<Criterion> criteria, String promptVersion, String model);

    /** Highest version for the goal, approved or not. */
    Optional<RoleProfile> findLatest(long goalId);

    /** Highest approved version: the bar resumes are judged against. */
    Optional<RoleProfile> findLatestApproved(long goalId);

    /** Latest version of every goal that has one, keyed by goal id (one query, for lists). */
    Map<Long, RoleProfile> findLatestPerGoal();

    /** Only for unapproved versions; approved ones never change. */
    void updateCriteria(long profileId, List<Criterion> criteria);

    /** A redraft replaces a draft's criteria and records the prompt and model that wrote them. Drafts only. */
    void replaceDraft(long profileId, List<Criterion> criteria, String promptVersion, String model);

    void approve(long profileId, String approvedBy);
}
