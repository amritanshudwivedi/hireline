package com.hireline.app.pipeline;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.hireline.core.candidate.AiFactsStatus;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.pipeline.BarChange;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.resume.ResumeFact;
import com.hireline.core.scoring.RankedCandidate;

/**
 * Who a profile change affects, from saved data with no AI (design rule 2): before approval, the open draft against
 * the live version (BarChange: who would start or stop meeting the bar); after approval, who meets every must-have
 * in the new version and did not in the one before, with their old and new rank. No web code: the goal page shows it.
 */
@Service
public class ProfileImpact {

    private final CandidateRepository candidates;
    private final ResumeFactRepository facts;
    private final RoleProfileRepository profiles;
    private final PipelineSettings settings;

    public ProfileImpact(CandidateRepository candidates, ResumeFactRepository facts, RoleProfileRepository profiles,
                         PipelineSettings settings) {
        this.candidates = candidates;
        this.facts = facts;
        this.profiles = profiles;
        this.settings = settings;
    }

    /** @param people everyone the change names, by id (gained and lost) */
    public record DraftPreview(int liveVersion, int draftVersion, BarChange.Result change, Map<Long, Candidate> people) {
    }

    public record Mover(Candidate candidate, int oldRank, int newRank) {
    }

    /** @param rescoring read resumes not scored against the new version yet (re-scoring runs in the background) */
    public record VersionChange(int version, int previous, List<Mover> nowMeetAll, int rescoring) {
    }

    /** The open draft against the live version; empty unless a draft sits over an approved version. */
    public Optional<DraftPreview> draftPreview(long goalId) {
        RoleProfile draft = profiles.findLatest(goalId).orElse(null);
        RoleProfile live = profiles.findLatestApproved(goalId).orElse(null);
        if (draft == null || live == null || draft.isApproved()) {
            return Optional.empty();
        }
        // Everyone whose resume was fully read, in the live version's rank order.
        Map<Long, Candidate> byId = new HashMap<>();
        Map<Long, List<ResumeFact>> pool = new LinkedHashMap<>();
        for (RankedCandidate r : ranked(goalId, live.version())) {
            Candidate c = r.candidate();
            if (c.aiFactsStatus() == AiFactsStatus.DONE) {
                byId.put(c.id(), c);
                pool.put(c.id(), facts.findByCandidate(c.id()));
            }
        }
        BarChange.Result change = BarChange.compare(live.criteria(), draft.criteria(), pool, settings.barScore());
        Map<Long, Candidate> people = new LinkedHashMap<>();
        change.gained().forEach(id -> people.put(id, byId.get(id)));
        change.lost().forEach(id -> people.put(id, byId.get(id)));
        return Optional.of(new DraftPreview(live.version(), draft.version(), change, people));
    }

    /** The latest approved version against the approved one before it; empty for a goal's first version. */
    public Optional<VersionChange> latestChange(long goalId) {
        RoleProfile now = profiles.findLatestApproved(goalId).orElse(null);
        if (now == null || now.version() < 2) {
            return Optional.empty();
        }
        RoleProfile before = profiles.find(goalId, now.version() - 1).filter(RoleProfile::isApproved).orElse(null);
        if (before == null) {
            return Optional.empty();
        }
        Map<Long, Integer> oldRanks = new HashMap<>();
        Map<Long, Boolean> metBefore = new HashMap<>();
        int rank = 0;
        for (RankedCandidate r : ranked(goalId, before.version())) {
            if (r.score() != null) {
                oldRanks.put(r.candidate().id(), ++rank);
                metBefore.put(r.candidate().id(), r.score().mustHavesMet());
            }
        }
        List<Mover> movers = new ArrayList<>();
        int scored = 0;
        int read = 0;
        rank = 0;
        for (RankedCandidate r : ranked(goalId, now.version())) {
            if (r.candidate().aiFactsStatus() == AiFactsStatus.DONE) {
                read++;
            }
            if (r.score() == null) {
                continue;
            }
            scored++;
            rank++;
            long id = r.candidate().id();
            // Only someone scored against the version before can have been moved by the change: a later applicant,
            // scored against this version only, is not listed.
            if (r.score().mustHavesMet() && metBefore.containsKey(id) && !metBefore.get(id)) {
                movers.add(new Mover(r.candidate(), oldRanks.get(id), rank));
            }
        }
        return Optional.of(new VersionChange(now.version(), before.version(), List.copyOf(movers), Math.max(0, read - scored)));
    }

    private List<RankedCandidate> ranked(long goalId, int version) {
        return candidates.findRanked(goalId, version, Math.max(1, candidates.countByGoal(goalId)), 0);
    }
}
