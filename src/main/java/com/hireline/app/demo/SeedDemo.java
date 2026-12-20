package com.hireline.app.demo;

import static com.hireline.app.demo.DemoData.CRITERIA;
import static com.hireline.app.demo.DemoData.SEED;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.hireline.app.company.CompanyContext;
import com.hireline.core.candidate.CandidateQuestion;
import com.hireline.core.port.CandidateQuestionRepository;
import com.hireline.app.demo.DemoData.Row;
import com.hireline.app.demo.DemoData.Script;
import com.hireline.app.demo.DemoData.Style;
import com.hireline.app.goal.RoundPlans;
import com.hireline.app.interview.InterviewSettings;
import com.hireline.app.interview.InterviewSpecs;
import com.hireline.core.candidate.Actor;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.CandidateSource;
import com.hireline.core.candidate.HireVerdict;
import com.hireline.core.candidate.Stage;
import com.hireline.core.candidate.StageEvent;
import com.hireline.core.candidate.StageRules;
import com.hireline.core.interview.CriticalToHire;
import com.hireline.core.interview.Decision;
import com.hireline.core.interview.EndedBy;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.InterviewDecision;
import com.hireline.core.interview.InterviewEvidence;
import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.interview.InterviewStage;
import com.hireline.core.interview.SkillScore;
import com.hireline.core.interview.TranscriptTurn;
import com.hireline.core.interviewer.Interviewer;
import com.hireline.core.pipeline.Funnel;
import com.hireline.core.port.BookingRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.DemoDatabase;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.InterviewerRepository;
import com.hireline.core.port.ManagerRepository;
import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.port.ResumeScoreRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.port.RoundFeedbackRepository;
import com.hireline.core.port.SlotSource;
import com.hireline.core.port.StageEventRepository;
import com.hireline.core.profile.PlanInUse;
import com.hireline.core.profile.ProfileDraft;
import com.hireline.core.profile.ProfileRules;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.profile.RoundPlan;
import com.hireline.core.resume.Match;
import com.hireline.core.resume.QuoteCheck;
import com.hireline.core.resume.ResumeFact;
import com.hireline.core.scheduling.Booking;
import com.hireline.core.scheduling.Slot;
import com.hireline.core.scoring.ResumeScorer;

/**
 * Empties the database and loads the demo ({@link DemoData}), in one transaction. Demo profile only.
 * <ul>
 *   <li>Everything is written through the app's ports, so the rows have the app's own shapes; SQL
 *       ({@link DemoDatabase}) only empties tables and backdates timestamps.</li>
 *   <li>No AI calls and no emails: the AI results are written as the app would save them, with prompt version
 *       and model "seed", and no email is queued.</li>
 *   <li>The seed checks itself with the app's rules and stops on the first problem: the profile passes
 *       ProfileRules, every move passes StageRules, every quote is found, and code's interview decision is the
 *       one the script expects. Scores come from ResumeScorer and decisions from InterviewDecision.</li>
 * </ul>
 */
@Service
@Profile("demo")
public class SeedDemo {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final List<InterviewStage> BUYER_PARTS = InterviewStage.PARTS;

    private final CompanyContext company;
    private final CandidateQuestionRepository questions;
    private final DemoDatabase db;
    private final GoalRepository goals;
    private final RoleProfileRepository profiles;
    private final CandidateRepository candidates;
    private final ResumeFactRepository facts;
    private final ResumeScoreRepository scores;
    private final InterviewRepository interviews;
    private final StageEventRepository events;
    private final InterviewerRepository interviewers;
    private final InterviewSpecs specs;
    private final RoundPlans roundPlans;
    private final InterviewSettings interviewSettings;
    private final TransactionTemplate tx;
    private final BookingRepository bookings;
    private final SlotSource slots;
    private final RoundFeedbackRepository roundFeedback;

    private final ManagerRepository manager;

    public SeedDemo(DemoDatabase db, GoalRepository goals, RoleProfileRepository profiles,
                    CandidateRepository candidates, ResumeFactRepository facts, ResumeScoreRepository scores,
                    InterviewRepository interviews, StageEventRepository events, InterviewerRepository interviewers,
                    InterviewSpecs specs, RoundPlans roundPlans, InterviewSettings interviewSettings,
                    TransactionTemplate tx, BookingRepository bookings, SlotSource slots,
                    RoundFeedbackRepository roundFeedback, CompanyContext company, CandidateQuestionRepository questions,
                    ManagerRepository manager) {
        this.manager = manager;
        this.company = company;
        this.questions = questions;
        this.roundFeedback = roundFeedback;
        this.bookings = bookings;
        this.slots = slots;
        this.db = db;
        this.goals = goals;
        this.profiles = profiles;
        this.candidates = candidates;
        this.facts = facts;
        this.scores = scores;
        this.interviews = interviews;
        this.events = events;
        this.interviewers = interviewers;
        this.specs = specs;
        this.roundPlans = roundPlans;
        this.interviewSettings = interviewSettings;
        this.tx = tx;
    }

    /** Which candidate to open for each talking point of the demo. */
    public record Guide(long goalId, long lowScoringCommunicator, long advancedOnBorderline, List<Long> expiredInvites,
                        long hired, List<Long> bookedInterviews, long openBookingLink, long interviewerFeedback,
                        String interviewerPage, String askPage, String managerPage) {

        public List<String> lines() {
            return List.of(
                    "Dashboard: /dashboard?goal=" + goalId + " (goal page: /goals/" + goalId + ")",
                    "Resume says \"excellent communicator\", scored 2 on communication in the AI interview: /candidates/"
                            + lowScoringCommunicator,
                    "Advanced against a BORDERLINE AI interview recommendation, with a reason: /candidates/"
                            + advancedOnBorderline,
                    "Interview invites that expired unopened (for the Phase 7 agent): " + String.join(", ",
                            expiredInvites.stream().map(id -> "/candidates/" + id).toList()),
                    "Hired: /candidates/" + hired,
                    "Booked a human-round interview through the booking link: " + String.join(", ",
                            bookedInterviews.stream().map(id -> "/candidates/" + id).toList()),
                    "Booking link sent, no time picked yet (its booking page is linked there): /candidates/"
                            + openBookingLink,
                    "Interviewer's verdict, notes and the AI summary of their transcript: /candidates/"
                            + interviewerFeedback + " (the interviewer's own page: " + interviewerPage + ")",
                    "Asked two questions on their Q&A page (one answered from the team document, one passed to you): /candidates/"
                            + openBookingLink + " (their page: " + askPage + ")",
                    "The hiring manager's chat (ask \"who are the finalists?\", then \"shortlist Tanvi Kulkarni, <reason>\";"
                            + " only finalists, who finished their last round, get a decision): "
                            + managerPage);
        }
    }

    public Guide reset() {
        return tx.execute(status -> load());
    }

    private Guide load() {
        db.emptyAppTables();
        company.loadSamplesIfEmpty();
        LocalDate deadline = DemoData.deadline(LocalDate.now());
        long goalId = goals.create(DemoData.RAW_TEXT, DemoData.PLAN.size()).id();
        goals.markDraftDone(goalId, DemoData.ROLE, DemoData.TARGET, deadline, DemoData.ASSUMPTIONS);

        InterviewSpec spec = specs.defaultSpec().withVersion(null).withSkills(DemoData.SKILLS);
        RoundPlan plan = roundPlans.prepare(DemoData.PLAN, spec);
        check(ProfileRules.check(new ProfileDraft(DemoData.ROLE, DemoData.TARGET, deadline, CRITERIA, plan, spec)),
                "profile");
        if (!CriticalToHire.byRound(CRITERIA, spec, plan).getOrDefault(1, List.of()).contains(DemoData.COMMUNICATION)) {
            throw new IllegalStateException("Seed: the AI interview must check '" + DemoData.COMMUNICATION + "'.");
        }
        check(DemoData.JOB_DESCRIPTION.problems(), "job description");
        RoleProfile draft = profiles.insert(goalId, 1, CRITERIA, plan, spec, SEED, SEED);
        profiles.updateJobDescription(draft.id(), DemoData.JOB_DESCRIPTION);
        require(profiles.approve(draft.id(), DemoData.RECRUITER, CRITERIA), "approve the profile");
        db.backdateGoal(goalId, days(DemoData.GOAL_DAYS_AGO));
        RoleProfile profile = profiles.find(goalId, 1).orElseThrow();

        Context ctx = new Context(goalId, roundPlans.inUse(profile).plan(), specs.forProfile(profile), interviewerIds());
        Map<Row, Long> ids = new LinkedHashMap<>();
        for (int i = 0; i < DemoData.ROWS.size(); i++) {
            ids.put(DemoData.ROWS.get(i), seed(DemoData.ROWS.get(i), i, ctx));
        }
        long expired = DemoData.ROWS.stream().filter(r -> r.style() == Style.EXPIRED).count();
        require(interviews.expireUnused() == expired, "expire the unopened invites");

        return new Guide(goalId,
                idOf(ids, r -> r.style() == Style.LOW_COMMS && r.communicator()),
                idOf(ids, r -> r.style() == Style.MIXED && r.reached().ordinal() > Stage.ROUND_1.ordinal()),
                ids.entrySet().stream().filter(e -> e.getKey().style() == Style.EXPIRED).map(Map.Entry::getValue).toList(),
                idOf(ids, r -> r.reached() == Stage.HIRED),
                ids.entrySet().stream().filter(e -> DemoData.BOOKED.contains(e.getKey().name())).map(Map.Entry::getValue)
                        .toList(),
                idOf(ids, r -> r.name().equals(DemoData.OPEN_BOOKING_LINK)),
                interviewerFeedback(idOf(ids, r -> r.name().equals(DemoData.INTERVIEWER_FEEDBACK))),
                "/interviewer/" + interviewerOf(idOf(ids, r -> r.name().equals(DemoData.INTERVIEWER_FEEDBACK))).accessToken()
                        + "?c=" + idOf(ids, r -> r.name().equals(DemoData.INTERVIEWER_FEEDBACK)),
                questionsAsked(idOf(ids, r -> r.name().equals(DemoData.OPEN_BOOKING_LINK))),
                "/manager/" + manager.token(goalId));
    }

    /**
     * Step 11: the made-up company documents, and two questions on one candidate's Q&A page, written through the
     * port as the app does: one answered from the team and process sources, one passed to the recruiter.
     */
    private String questionsAsked(long candidateId) {
        Set<String> sources = company.current().stream().map(doc -> doc.kind().sourceId()).collect(Collectors.toSet());
        sources.add("process");
        require(sources.containsAll(DemoData.ANSWER_SOURCES), "cite only sources the Q&A has");
        CandidateQuestion answered = questions.add(candidateId, DemoData.QUESTION_ANSWERED).orElseThrow();
        require(questions.answered(answered.id(), DemoData.ANSWER, DemoData.ANSWER_SOURCES, "seed", "seed"),
                "answer the seeded question");
        CandidateQuestion passed = questions.add(candidateId, DemoData.QUESTION_FOR_RECRUITER).orElseThrow();
        require(questions.forRecruiter(passed.id(), DemoData.FOR_RECRUITER_REASON, "seed", "seed"),
                "pass the seeded question to the recruiter");
        return "/ask/" + candidates.find(candidateId).orElseThrow().accessToken();
    }

    /**
     * The interviewer's verdict from their own page, with a transcript and its summary. Written as the app does
     * (the feedback port), checked as it is (every quote must be in the transcript); "seed" as prompt and model.
     */
    private long interviewerFeedback(long candidateId) {
        Candidate candidate = candidates.find(candidateId).orElseThrow();
        Interviewer interviewer = interviewerOf(candidateId);
        Stream.concat(DemoData.SUMMARY.strengths().stream(), DemoData.SUMMARY.concerns().stream()).forEach(p -> {
            if (!QuoteCheck.isInResume(p.quote(), DemoData.TRANSCRIPT)) {
                throw new IllegalStateException("Seed: summary quote not in the transcript: " + p.quote());
            }
        });
        var saved = roundFeedback.addFromInterviewer(candidateId, candidate.stage(), interviewer.id(), HireVerdict.STRONG_HIRE,
                DemoData.FEEDBACK_NOTES, DemoData.TRANSCRIPT);
        require(roundFeedback.saveSummary(saved.id(), DemoData.SUMMARY, SEED, SEED), "summarize the seeded transcript");
        return candidateId;
    }

    /** The interviewer picked on the move into the round the candidate is in. */
    private Interviewer interviewerOf(long candidateId) {
        Candidate candidate = candidates.find(candidateId).orElseThrow();
        return events.findByCandidate(candidateId).stream().map(logged -> logged.event())
                .filter(e -> e.to() == candidate.stage() && e.interviewerId() != null)
                .reduce((first, second) -> second)
                .flatMap(e -> interviewers.find(e.interviewerId()))
                .orElseThrow(() -> new IllegalStateException("Seed: no interviewer for " + candidate.name()));
    }

    private record Context(long goalId, RoundPlan plan, InterviewSpec spec, Map<Stage, Long> interviewers) {
    }

    /** One candidate: resume and facts, then one forward move every 3 days, then the reject if any. */
    private long seed(Row row, int index, Context ctx) {
        String resume = resume(row, index);
        Candidate candidate = candidates.create(ctx.goalId(), row.name(), row.email(), null, resume, row.source());
        long id = candidate.id();
        db.backdateCandidate(id, days(row.daysAgo()));
        boolean upload = row.source() == CandidateSource.UPLOAD;
        events.record(StageEvent.entry(id, upload ? Actor.RECRUITER : Actor.CANDIDATE,
                upload ? "Resume uploaded" : "Applied via job page"));
        db.backdateLatestStageEvent(id, days(row.daysAgo()));

        List<ResumeFact> read = facts(row, index, resume);
        facts.addMissing(id, read);
        candidates.markFactsDone(id, row.name());
        scores.save(id, 1, ResumeScorer.score(CRITERIA, read));

        List<Stage> order = Funnel.order(ctx.plan().size());
        Stage at = Stage.APPLIED;
        Decision recommendation = null;
        int moves = 0;
        for (Stage to : order.subList(1, order.indexOf(row.reached()) + 1)) {
            moves++;
            Duration when = days(row.daysAgo() - 3 * moves);
            move(ctx, row, id, at, to, reason(row, at, to, recommendation), recommendation, when);
            if (to == Stage.ROUND_1) {
                recommendation = interview(ctx, row, id, when);
            }
            at = to;
        }
        if (row.rejected()) {
            Duration rejectedAt = days(row.daysAgo() - 3 * moves - 2);
            if (StageRules.isHumanRound(ctx.plan(), at)) {
                // A human round ends in the interviewer's verdict, then the recruiter's reject: "Do not hire" from
                // the interviewer picked for the round, with the reject's reason as their notes, a day before it.
                roundFeedback.addFromInterviewer(id, at, ctx.interviewers().get(at), HireVerdict.NO_HIRE, row.note(), null);
                db.backdateLatestFeedback(id, rejectedAt.plusDays(1));
            }
            move(ctx, row, id, at, Stage.REJECTED, row.note(), recommendation, rejectedAt);
        }
        return id;
    }

    private static String reason(Row row, Stage from, Stage to, Decision recommendation) {
        return switch (to) {
            case SCREENED -> "Meets the must-haves on the resume.";
            case ROUND_1 -> "Invited to the AI interview";
            case ROUND_2 -> recommendation == Decision.ADVANCE
                    ? "Followed the AI interview's recommendation (ADVANCE)." : row.note();
            default -> DemoData.NOTES.get(to);
        };
    }

    /** A recruiter's move, checked by StageRules and recorded the way MoveStage records it (no stage email). */
    private void move(Context ctx, Row row, long id, Stage from, Stage to, String reason, Decision recommendation,
                      Duration when) {
        Decision rec = from == Stage.ROUND_1 ? recommendation : null;
        Long interviewerId = StageRules.isHumanRound(ctx.plan(), to) ? ctx.interviewers().get(to) : null;
        StageRules.Check check = StageRules.check(new StageRules.Context(from, ctx.plan(), null, rec), to, reason,
                interviewerId != null);
        check(check.problems(), row.name() + " " + from + " → " + to);
        boolean moved = to == Stage.ROUND_1
                ? candidates.enterRoundOne(id, 1, PlanInUse.Source.PROFILE)
                : candidates.moveStage(id, from, to);
        require(moved, "move " + row.name() + " to " + to);
        events.record(new StageEvent(id, from, to, Actor.RECRUITER, reason, rec, check.override(), interviewerId,
                StageEvent.Source.MANUAL));
        db.backdateLatestStageEvent(id, when);
        if (interviewerId != null && to == row.reached() && !row.rejected()) {
            bookingLink(row, id, to, interviewerId, when);
        }
    }

    /**
     * The link a move into a human round makes, as in the app. Only for candidates still in that round: no emails
     * are seeded, and closed links on everyone who moved on would only be noise. Two candidates booked the first
     * free slot a day after the move; the others' links are open or expired, by how long ago they moved.
     */
    private void bookingLink(Row row, long candidateId, Stage round, long interviewerId, Duration when) {
        Duration validFor = interviewSettings.linkValidFor();
        Booking link = bookings.createLink(candidateId, round, interviewerId, token(), validFor);
        if (DemoData.BOOKED.contains(row.name())) {
            Set<Instant> taken = bookings.bookedStarts(interviewerId);
            Slot slot = slots.freeSlots(interviewerId, Instant.now()).stream()
                    .filter(s -> !taken.contains(s.start())).findFirst()
                    .orElseThrow(() -> new IllegalStateException("Seed: no free slot for " + row.name()));
            require(bookings.book(link.id(), slot), "book a slot for " + row.name());
        }
        db.backdateBooking(link.id(), when, validFor);
    }

    /**
     * The AI interview, invited at {@code when}: started an hour later, five candidate messages with the spec's
     * scripted buyer lines between them, finished by the candidate, then scored. An EXPIRED one is only invited.
     *
     * @return code's decision, or null for an invite never opened
     */
    private Decision interview(Context ctx, Row row, long candidateId, Duration when) {
        Duration validFor = interviewSettings.linkValidFor();
        Interview interview = interviews.create(candidateId, token(), ctx.spec().version(), validFor);
        long id = interview.id();
        if (row.style() == Style.EXPIRED) {
            db.backdateInterview(id, when, validFor);
            return null;
        }
        Script script = DemoData.SCRIPTS.get(row.style());
        Instant start = Instant.now().minus(when).plus(Duration.ofHours(1));
        require(interviews.start(id, TranscriptTurn.scriptedBuyer(ctx.spec().opening(), InterviewStage.OPENING, false,
                start)), "start the interview of " + row.name());
        List<String> messages = new ArrayList<>(script.messages());
        messages.set(0, messages.getFirst().formatted(row.name().split(" ")[0]));
        for (int i = 0; i < messages.size(); i++) {
            Instant sent = start.plus(Duration.ofMinutes(4L * i + 2));
            require(interviews.addCandidateMessage(id, TranscriptTurn.candidate(messages.get(i), sent)),
                    "add a message for " + row.name());
            if (i < BUYER_PARTS.size()) {
                InterviewStage part = BUYER_PARTS.get(i);
                interviews.addBuyerReply(id, TranscriptTurn.scriptedBuyer(ctx.spec().fallbacks().get(part), part, false,
                        sent.plus(Duration.ofMinutes(1))));
            }
        }
        require(interviews.complete(id, EndedBy.CANDIDATE), "complete the interview of " + row.name());

        String candidateText = String.join("\n", messages);
        List<SkillScore> skillScores = new ArrayList<>();
        for (int k = 0; k < ctx.spec().skills().size(); k++) {
            int score = script.scores()[k];
            String quote = script.quotes().get(k);
            boolean verified = InterviewEvidence.isVerified(score, quote, candidateText);
            require(verified, "find the quote '" + quote + "'");
            skillScores.add(SkillScore.rated(ctx.spec().skills().get(k), score, quote, script.reasons().get(k), true));
        }
        InterviewDecision.Result decision = InterviewDecision.decide(skillScores, false);
        require(decision.decision() == script.summary().aiRecommendation(),
                "get " + script.summary().aiRecommendation() + " for " + row.style() + " (code said " + decision.decision() + ")");
        interviews.saveScoring(id, skillScores, script.summary(), decision.decision(), decision.reasons(), false, null,
                SEED, SEED);
        db.backdateInterview(id, when, validFor);
        return decision.decision();
    }

    /** Name, contact, then one line per criterion the resume shows. */
    static String resume(Row row, int index) {
        StringBuilder text = new StringBuilder(row.name()).append('\n').append(row.email())
                .append("\n\nSales Development Representative\n\nExperience\n");
        for (int k = 0; k < row.matches().length(); k++) {
            line(row, index, k).ifPresent(line -> text.append("- ").append(line).append('\n'));
        }
        if (row.communicator()) {
            text.append("- ").append(DemoData.COMMUNICATOR_LINE).append('\n');
        }
        return text.append("\nLanguages: English, Hindi\n").toString();
    }

    /** The facts the AI would have read: the resume's line as value and quote, verified by code. */
    static List<ResumeFact> facts(Row row, int index, String resume) {
        List<ResumeFact> read = new ArrayList<>();
        for (int k = 0; k < row.matches().length(); k++) {
            String criterion = CRITERIA.get(k).name();
            Match match = switch (row.matches().charAt(k)) {
                case 'Y' -> Match.YES;
                case 'P' -> Match.PARTIAL;
                case 'N' -> Match.NO;
                default -> throw new IllegalStateException("Seed: match must be Y, P or N for " + row.name());
            };
            String line = line(row, index, k).orElse(null);
            if (line == null) {
                read.add(new ResumeFact(criterion, match, "Not shown in the resume", "", false, SEED, SEED));
                continue;
            }
            require(QuoteCheck.isInResume(line, resume), "find '" + line + "' in the resume of " + row.name());
            read.add(new ResumeFact(criterion, match, line, line, true, SEED, SEED));
        }
        return read;
    }

    /** YES lines come first in DemoData.LINES, then PARTIAL; alternate candidates get the other wording. */
    private static Optional<String> line(Row row, int index, int criterion) {
        List<String> lines = DemoData.LINES.get(criterion);
        return switch (row.matches().charAt(criterion)) {
            case 'Y' -> Optional.of(lines.get(index % 2));
            case 'P' -> Optional.of(lines.get(2 + index % 2));
            default -> Optional.empty();
        };
    }

    private Map<Stage, Long> interviewerIds() {
        Map<Stage, Long> ids = new EnumMap<>(Stage.class);
        List<Interviewer> active = interviewers.findActive();
        DemoData.INTERVIEWERS.forEach((stage, name) -> ids.put(stage, active.stream()
                .filter(i -> i.name().equals(name)).map(Interviewer::id).findFirst()
                .orElseThrow(() -> new IllegalStateException("Seed: no active interviewer " + name))));
        return ids;
    }

    private static long idOf(Map<Row, Long> ids, Predicate<Row> which) {
        return ids.entrySet().stream().filter(e -> which.test(e.getKey())).map(Map.Entry::getValue).findFirst()
                .orElseThrow(() -> new IllegalStateException("Seed: no candidate for a demo talking point"));
    }

    private static Duration days(int days) {
        return Duration.ofDays(days);
    }

    private static String token() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static void check(List<String> problems, String what) {
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Seed: " + what + " breaks the app's rules: " + problems);
        }
    }

    private static void require(boolean ok, String what) {
        if (!ok) {
            throw new IllegalStateException("Seed: could not " + what + ".");
        }
    }
}
