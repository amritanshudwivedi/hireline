package com.hireline.app.demo;

import java.util.List;
import java.util.Map;
import java.util.Set;

import com.hireline.app.demo.DemoData.Row;
import com.hireline.core.candidate.HireVerdict;
import com.hireline.core.candidate.Stage;
import com.hireline.core.goal.Intake;
import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.interview.Skill;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.JobDescription;
import com.hireline.core.profile.RoundPlan;

/**
 * One seeded goal: what {@link SeedDemo} needs to write it. The SDR goal is {@link DemoData#SDR}; the others are in
 * {@link DemoGoals}.
 *
 * @param daysAgo       when the goal was created
 * @param communication the critical-to-hire item, checked in the AI interview (never read from a CV)
 * @param spec          the AI interview: null means the built-in sales role-play with {@code skills}
 * @param lines         per resume criterion (criteria order, the critical-to-hire item left out): two YES lines, then
 *                      two PARTIAL lines; each line is also the fact's quote
 * @param resumeTitle   the job title at the top of each made-up resume
 * @param interviewers  who runs each human round (seeded interviewers, by name)
 * @param notes         the recruiter's notes for moves into later human rounds, OFFER and HIRED
 * @param booked        candidates who booked their human round a day after moving into it
 * @param verdicts      candidates still in a human round whose interviewer sent a verdict
 * @param intake        the AI intake chat the goal was drafted from; null when it asked nothing
 * @param approved      false: the profile is a draft waiting for the manager's approval (no candidates yet)
 */
record DemoGoal(String label, String rawText, String role, int target, int deadlineInDays, int daysAgo,
                List<String> assumptions, List<Criterion> criteria, String communication, RoundPlan plan,
                List<Skill> skills, InterviewSpec spec, JobDescription jobDescription, List<List<String>> lines,
                String resumeTitle, List<Row> rows, Map<Stage, String> interviewers, Map<Stage, String> notes,
                Set<String> booked, Map<String, Verdict> verdicts, Intake intake, boolean approved) {

    /** An interviewer's verdict and notes, sent from their own page. */
    record Verdict(HireVerdict verdict, String notes) {
    }
}
