package com.hireline.app.qa;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.hireline.app.company.CompanyContext;
import com.hireline.app.goal.RoundPlans;
import com.hireline.core.candidate.Candidate;
import com.hireline.app.interview.InterviewSettings;
import com.hireline.app.scheduling.SchedulingSettings;
import com.hireline.core.company.CompanyDoc;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.DefaultRoundPlan;
import com.hireline.core.profile.Importance;
import com.hireline.core.profile.JobDescription;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundOwner;
import com.hireline.core.profile.RoundPlan;

/**
 * The only things the Q&A may answer from (step 11): the company documents, what the public job page shows (the
 * approved JD and requirements), and the interview process (the approved round plan and code's own limits).
 * Never anything about a candidate: no scores, stages, interviews or other candidates. The AI cannot leak what
 * it is never given.
 */
@Component
class QaSources {

    record Source(String id, String title, String text) {
    }

    private final CompanyContext company;
    private final RoleProfileRepository profiles;
    private final InterviewSettings interview;
    private final SchedulingSettings scheduling;

    private final RoundPlans roundPlans;

    QaSources(CompanyContext company, RoleProfileRepository profiles, InterviewSettings interview,
              SchedulingSettings scheduling, RoundPlans roundPlans) {
        this.roundPlans = roundPlans;
        this.company = company;
        this.profiles = profiles;
        this.interview = interview;
        this.scheduling = scheduling;
    }

    /** The job as on the job page (latest approved profile), and the process of the plan this candidate follows. */
    List<Source> forCandidate(Candidate candidate) {
        long goalId = candidate.goalId();
        List<Source> sources = new ArrayList<>();
        for (CompanyDoc doc : company.current()) {
            sources.add(new Source(doc.kind().sourceId(), doc.title(), doc.body()));
        }
        RoleProfile profile = profiles.findLatestApproved(goalId).orElse(null);
        if (profile != null) {
            sources.add(new Source("job", "Job description and requirements", job(profile)));
        }
        // Their pinned plan once they entered round 1 (a newer profile may have another number of rounds).
        RoleProfile planned = candidate.roundPlanVersion() != null
                ? profiles.find(goalId, candidate.roundPlanVersion()).orElse(profile) : profile;
        RoundPlan plan = planned == null ? DefaultRoundPlan.PLAN : roundPlans.inUse(planned).plan();
        sources.add(new Source("process", "Interview process", process(plan)));
        return sources;
    }

    private static String job(RoleProfile profile) {
        StringBuilder text = new StringBuilder();
        JobDescription jd = profile.jobDescription();
        if (jd != null) {
            text.append(jd.summary()).append("\n\nWhat you will do:\n");
            jd.responsibilities().forEach(line -> text.append("- ").append(line).append('\n'));
            text.append("\nWhat we look for:\n");
            jd.lookingFor().forEach(line -> text.append("- ").append(line).append('\n'));
            text.append('\n');
        }
        text.append("Must-haves: ").append(names(profile.criteria(), Importance.MUST));
        String nice = names(profile.criteria(), Importance.NICE);
        if (!nice.isEmpty()) {
            text.append("\nNice-to-haves: ").append(nice);
        }
        String interviewed = names(profile.criteria(), Importance.CRITICAL);
        if (!interviewed.isEmpty()) {
            text.append("\nChecked in the interview: ").append(interviewed);
        }
        return text.toString();
    }

    private String process(RoundPlan plan) {
        StringBuilder text = new StringBuilder();
        List<Round> rounds = plan.rounds();
        for (int i = 0; i < rounds.size(); i++) {
            Round round = rounds.get(i);
            text.append("Round ").append(i + 1).append(": ").append(round.name());
            if (round.owner() == RoundOwner.AI) {
                text.append(". An AI chat interview: a short role-play call, typed, by a private link sent by email."
                        + " The link lasts ").append(interview.linkValidFor().toDays()).append(" days; the call ends after ")
                        .append(interview.maxCandidateTurns()).append(" messages from the candidate or ")
                        .append(interview.maxDuration().toMinutes()).append(" minutes. A person at the company reviews the"
                                + " result and decides; the AI does not.");
            } else {
                text.append(". With ").append(round.ownerRole() == null ? "a person from the team" : "the " + round.ownerRole())
                        .append(". The candidate picks a time from a booking link sent by email and can change it up to ")
                        .append(scheduling.maxChanges()).append(" times, until ")
                        .append(scheduling.changesCloseBefore().toHours()).append(" hours before.");
            }
            if (round.checks() != null && !round.checks().isBlank()) {
                text.append(" What it checks: ").append(round.checks());
            }
            text.append('\n');
        }
        text.append("After the last round: an offer. Candidates hear from the company by email at each step.");
        return text.toString();
    }

    private static String names(List<Criterion> criteria, Importance importance) {
        return criteria.stream().filter(c -> c.importance() == importance).map(Criterion::name)
                .collect(Collectors.joining(", "));
    }
}
