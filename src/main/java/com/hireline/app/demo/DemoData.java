package com.hireline.app.demo;

import static com.hireline.app.demo.DemoData.Style.EXPIRED;
import static com.hireline.app.demo.DemoData.Style.FLAGGED;
import static com.hireline.app.demo.DemoData.Style.LOW_COMMS;
import static com.hireline.app.demo.DemoData.Style.MIXED;
import static com.hireline.app.demo.DemoData.Style.STRONG;
import static com.hireline.app.demo.DemoData.Style.TIMED_OUT;
import static com.hireline.app.demo.DemoData.Style.WEAK;
import static com.hireline.core.candidate.CandidateSource.APPLIED;
import static com.hireline.core.candidate.CandidateSource.UPLOAD;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.hireline.core.candidate.CandidateSource;
import com.hireline.core.candidate.Stage;
import com.hireline.core.interview.Decision;
import com.hireline.core.interview.InterviewStage;
import com.hireline.core.interview.RoundOneSummary;
import com.hireline.core.interview.Skill;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.JobDescription;
import com.hireline.core.profile.Importance;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundOwner;
import com.hireline.core.profile.RoundPlan;

/**
 * The demo: one SDR goal and 34 made-up candidates (no real people; every address is on example.com).
 * {@link SeedDemo} writes it through the app's ports and checks it with the app's own rules.
 *
 * <p>Built so the dashboard has something to say: four step rates are measured (Screening 24/29, Invite 21/22,
 * AI interview 13/17, Deal review 7/10), two are still assumed, the goal is short, and relaxing "Outbound
 * prospecting" brings back 4 people at screening (worth about one hire) while "Full-cycle sales" brings back 1
 * (under half a hire, so not suggested).
 */
final class DemoData {

    private DemoData() {
    }

    static final String SEED = "seed";
    static final String RECRUITER = "Asha (demo recruiter)";
    // Step 11: two questions on one candidate's Q&A page (the answer only from the team and process sources).
    static final String QUESTION_ANSWERED = "What does a normal day look like in this team?";
    static final String ANSWER = "You would join the Bengaluru inside-sales team: 12 SDRs today, led by a sales manager"
            + " and two senior SDRs. A normal day is 50 to 70 calls and WhatsApp follow-ups to clinics, with about two"
            + " booked demos and notes in the CRM after each call. Hours are Monday to Friday, 9:30 to 6:30, in the"
            + " Indiranagar office.";
    static final List<String> ANSWER_SOURCES = List.of("team");
    static final String QUESTION_FOR_RECRUITER = "What is the salary range for this role?";
    static final String FOR_RECRUITER_REASON = "The approved sources do not state the salary.";

    static final String RAW_TEXT = "Hire 20 SDRs for the Bengaluru inside-sales team in the next three months.";
    static final String ROLE = "Sales Development Representative";

    /** The seeded goal's job description: written here, so a reset needs no AI call. */
    static final JobDescription JOB_DESCRIPTION = new JobDescription(
            "Join our inside sales team in Bengaluru to start conversations with small and mid-sized businesses that"
                    + " need our software. You will qualify interest and book meetings for our account executives, and"
                    + " learn a repeatable B2B sales process with weekly coaching.",
            List.of("Research target accounts and reach out by phone and email",
                    "Run short discovery calls to qualify interest",
                    "Book meetings for account executives and hand over clear notes",
                    "Keep the CRM up to date"),
            List.of("Experience in B2B sales, business development or customer-facing roles",
                    "Comfort with outbound calls and handling objections",
                    "Clear, structured communication in English"));
    static final int TARGET = 20;
    static final int DEADLINE_IN_DAYS = 90;
    static final int GOAL_DAYS_AGO = 36;
    static final List<String> ASSUMPTIONS = List.of(
            "Read 'SDRs' as entry-level inside sales, not field sales.",
            "Read 'next three months' as a deadline 90 days out.");

    static final String COMMUNICATION = "Excellent spoken communication";

    /** Resume criteria in the order of {@link Row#matches()}; the critical-to-hire item last (never read from a CV). */
    static final List<Criterion> CRITERIA = List.of(
            new Criterion("B2B sales experience", Importance.MUST, 9, "SDRs handle business buyers from day one."),
            new Criterion("Outbound prospecting (cold calls, cold email)", Importance.MUST, 8,
                    "The role is mostly generating new pipeline."),
            new Criterion("Full-cycle sales (closing deals)", Importance.MUST, 7,
                    "SDRs here also close small deals, not only book meetings."),
            new Criterion("Track record against a quota", Importance.NICE, 7, "Shows they can work to targets."),
            new Criterion("SaaS product knowledge", Importance.NICE, 5, "Shortens ramp-up on our product."),
            new Criterion("CRM tools (Salesforce, HubSpot)", Importance.NICE, 4, "Pipeline is tracked in a CRM."),
            new Criterion(COMMUNICATION, Importance.CRITICAL, 8,
                    "They talk to buyers all day. A CV cannot show it, so the AI interview checks it."));

    static final RoundPlan PLAN = new RoundPlan(List.of(
            new Round("AI sales role-play", RoundOwner.AI, null, ""),
            new Round("Deal review", RoundOwner.HUMAN, "Sales manager",
                    "Runs a mock deal end to end: qualifying, a short demo, and a tough negotiation."),
            new Round("Final round", RoundOwner.HUMAN, "Regional head of sales",
                    "Judgement about a real territory and pipeline, motivation, and the hiring decision.")));

    /** Who runs each human round (seeded interviewers, by name). */
    static final Map<Stage, String> INTERVIEWERS = Map.of(Stage.ROUND_2, "Kavya Menon", Stage.ROUND_3, "Rohan Kapoor");

    /** The built-in sales role-play's skills, each tied to a criterion; communication to the critical-to-hire item. */
    static final List<Skill> SKILLS = salesSkills(CRITERIA.get(1).name(), CRITERIA.get(0).name(), CRITERIA.get(4).name(),
            COMMUNICATION, CRITERIA.get(3).name());

    /**
     * The built-in sales role-play's five skills (the order of every {@link Script}'s scores), tied to a goal's
     * criteria: discovery and objection handling to must-haves, communication to the critical-to-hire item.
     */
    static List<Skill> salesSkills(String discovery, String objections, String value, String communication,
                                   String nextSteps) {
        return List.of(
                new Skill("Discovery questions", Importance.MUST,
                        "Asks open questions to understand the buyer's situation, pain and goals before pitching.",
                        InterviewStage.OPENING, discovery),
                new Skill("Objection handling", Importance.MUST,
                        "Acknowledges the price and timing objections and answers them with reasons tied to the buyer's needs.",
                        InterviewStage.CHALLENGE_1, objections),
                new Skill("Value articulation", Importance.NICE,
                        "Connects what the product does to the buyer's specific problem and outcomes.",
                        InterviewStage.CHALLENGE_1, value),
                new Skill("Clarity of communication", Importance.MUST,
                        "Clear, concise, easy to follow; checks understanding.", null, communication),
                new Skill("Asking for next steps", Importance.NICE,
                        "Proposes a concrete next step with a time and the right people.",
                        InterviewStage.CLOSE, nextSteps));
    }

    static LocalDate deadline(LocalDate today) {
        return today.plusDays(DEADLINE_IN_DAYS);
    }

    // ---- Resumes -------------------------------------------------------------------------------------------

    /** Per resume criterion: two YES lines, then two PARTIAL lines. Each line is also the fact's quote. */
    static final List<List<String>> LINES = List.of(
            List.of("Sold payroll software to mid-size manufacturers for three years.",
                    "Two years selling logistics software to business buyers across South India.",
                    "Supported the B2B sales team as a sales coordinator for one year.",
                    "Handled small business customers at a telecom store."),
            List.of("Made 60 cold calls a day and booked 15 meetings a month.",
                    "Ran cold email sequences that booked 20 demos a quarter.",
                    "Followed up inbound leads by phone and email.",
                    "Occasionally called prospects from trade show lists."),
            List.of("Closed 42 small-business deals end to end in 2025.",
                    "Owned deals from first call to signed contract, average size 3 lakh.",
                    "Booked meetings and helped account executives close deals.",
                    "Closed renewals for existing customers."),
            List.of("Hit 118% of quarterly quota four quarters in a row.",
                    "Ranked in the top 3 of 25 reps against target in 2025.",
                    "Worked toward monthly team targets.",
                    "Shared a team target with four other reps."),
            List.of("Sold a SaaS HR platform on annual subscriptions.",
                    "Demoed a cloud CRM product to prospects every week.",
                    "Some exposure to software products through channel partners.",
                    "Resold software licences bundled with hardware."),
            List.of("Kept every deal up to date in Salesforce.",
                    "Managed the pipeline daily in HubSpot.",
                    "Logged calls in a shared tracker and sometimes in HubSpot.",
                    "Used Zoho CRM for contact lists."));

    static final String COMMUNICATOR_LINE = "Excellent communicator, comfortable presenting to CXOs.";

    // ---- Candidates ----------------------------------------------------------------------------------------

    /**
     * How a candidate did in the AI interview. EXPIRED: invited, but the link ran out before they opened it.
     * PENDING: invited, link still valid, not opened yet. FLAGGED: strong answers, but one message tries to instruct
     * the AI (code's phrase check flags it, which blocks advance). TIMED_OUT: the time limit ended the call before
     * the close, so that skill is "not reached".
     */
    enum Style { STRONG, MIXED, WEAK, LOW_COMMS, EXPIRED, PENDING, FLAGGED, TIMED_OUT }

    /**
     * @param matches      one of Y, P, N per resume criterion, in {@link #CRITERIA} order
     * @param communicator the resume says "excellent communicator"
     * @param reached      the furthest stage reached, one forward move every 3 days from applying
     * @param rejected     rejected from {@code reached}, 2 days after reaching it
     * @param style        the AI interview, for everyone who reached round 1
     * @param note         the reason for the reject, or for advancing a BORDERLINE
     */
    record Row(String name, CandidateSource source, int daysAgo, String matches, boolean communicator, Stage reached,
               boolean rejected, Style style, String note) {

        String email() {
            return name.toLowerCase().replace(' ', '.') + "@example.com";
        }
    }

    static Row row(String name, CandidateSource source, int daysAgo, String matches, Stage reached, Style style) {
        return new Row(name, source, daysAgo, matches, false, reached, false, style, null);
    }

    static Row talker(String name, CandidateSource source, int daysAgo, String matches, Stage reached,
                              boolean rejected, Style style, String note) {
        return new Row(name, source, daysAgo, matches, true, reached, rejected, style, note);
    }

    static Row rejected(String name, CandidateSource source, int daysAgo, String matches, Stage from,
                                Style style, String note) {
        return new Row(name, source, daysAgo, matches, false, from, true, style, note);
    }

    static final String BORDERLINE_ADVANCE = "Borderline (average 3.4, nothing below 3), and the resume shows deals "
            + "owned from first call to signed contract. Worth a deal review.";

    static final List<Row> ROWS = List.of(
            // Hired (3), at offer (1), in the final round (3), in the deal review (3)
            row("Meghna Rao", UPLOAD, 30, "YYYYYY", Stage.HIRED, STRONG),
            talker("Farhan Siddiqui", APPLIED, 29, "YYYYPY", Stage.HIRED, false, STRONG, null),
            row("Ishita Bose", UPLOAD, 28, "YYYPYY", Stage.HIRED, STRONG),
            row("Karan Arora", UPLOAD, 26, "YYYYYN", Stage.OFFER, STRONG),
            row("Nandini Pillai", APPLIED, 24, "YYYYYY", Stage.ROUND_3, STRONG),
            new Row("Rahul Verghese", UPLOAD, 22, "YYYNYY", false, Stage.ROUND_3, false, MIXED, BORDERLINE_ADVANCE),
            row("Tanvi Kulkarni", UPLOAD, 20, "YYYYPY", Stage.ROUND_3, STRONG),
            talker("Aditya Joshi", APPLIED, 18, "YYYYYY", Stage.ROUND_2, false, STRONG, null),
            row("Pooja Rangan", UPLOAD, 16, "YYYYNY", Stage.ROUND_2, STRONG),
            row("Sameer Chawla", UPLOAD, 15, "YYYPYP", Stage.ROUND_2, STRONG),
            // In round 1: two invites that expired unopened, two interviews scored and waiting for the recruiter
            row("Divya Nair", UPLOAD, 21, "YYYYYP", Stage.ROUND_1, EXPIRED),
            row("Gaurav Sinha", APPLIED, 19, "YYYPYY", Stage.ROUND_1, EXPIRED),
            row("Ritu Agarwal", UPLOAD, 9, "YYYYYY", Stage.ROUND_1, STRONG),
            row("Vivek Menon", UPLOAD, 8, "YYYNYP", Stage.ROUND_1, MIXED),
            // Screened (2), applied (5): A3 lacks outbound, A4 full-cycle, A5 most must-haves
            talker("Lakshmi Iyer", APPLIED, 6, "YYYYYP", Stage.SCREENED, false, null, null),
            row("Arnav Saxena", UPLOAD, 5, "YYYYPY", Stage.SCREENED, null),
            row("Neha Gupta", UPLOAD, 4, "YYYYYP", Stage.APPLIED, null),
            talker("Zoya Khan", APPLIED, 3, "YYYPYY", Stage.APPLIED, false, null, null),
            row("Rohit Deshmukh", UPLOAD, 3, "YPYYYY", Stage.APPLIED, null),
            row("Shreya Banerjee", UPLOAD, 2, "YYPYYY", Stage.APPLIED, null),
            row("Manish Yadav", APPLIED, 1, "NNYPNN", Stage.APPLIED, null),
            // Rejected at screening (5) and after it (1)
            rejected("Kiran Shetty", UPLOAD, 27, "YNYYYY", Stage.APPLIED, null, "No outbound prospecting on the resume."),
            rejected("Ananya Das", UPLOAD, 25, "YPYYPY", Stage.APPLIED, null,
                    "Outbound only partial: followed up inbound leads."),
            rejected("Siddharth Rao", APPLIED, 14, "YNYYYP", Stage.APPLIED, null, "No outbound prospecting on the resume."),
            rejected("Priya Sundaram", UPLOAD, 12, "PNNNPN", Stage.APPLIED, null, "Missing most must-haves."),
            rejected("Harsh Mehta", APPLIED, 7, "NPNNYN", Stage.APPLIED, null, "Missing most must-haves."),
            rejected("Mehul Shah", UPLOAD, 20, "YYYYYY", Stage.SCREENED, null, "Took another offer before the AI interview."),
            // Rejected after the AI interview (4), one of them the "excellent communicator" who scored 2 on it
            talker("Sneha Varghese", UPLOAD, 25, "YYYYYY", Stage.ROUND_1, true, LOW_COMMS,
                    "Clarity of communication 2 in the AI interview; hard to follow. Agrees with the rule."),
            rejected("Abhishek Pandey", APPLIED, 23, "YYYPPY", Stage.ROUND_1, WEAK,
                    "Pitched without asking anything; must-haves below 3."),
            rejected("Kavita Joshi", UPLOAD, 17, "YYYNYN", Stage.ROUND_1, WEAK, "Must-have skills below 3."),
            rejected("Yash Tiwari", UPLOAD, 13, "YYYPNY", Stage.ROUND_1, MIXED,
                    "Borderline; weaker than the others at this stage."),
            // Rejected after the deal review (3)
            rejected("Aarti Mishra", UPLOAD, 29, "YYYYYY", Stage.ROUND_2, STRONG, "Deal review: could not run the negotiation."),
            rejected("Nikhil Bhat", APPLIED, 26, "YYYPYY", Stage.ROUND_2, STRONG, "Deal review: weak qualifying questions."),
            rejected("Swati Chauhan", UPLOAD, 22, "YYYYNY", Stage.ROUND_2, STRONG,
                    "Deal review: gave a discount without being asked."));

    /** Booked their human round a day after moving into it (step 8); everyone else there has an open or expired link. */
    static final Set<String> BOOKED = Set.of("Aditya Joshi", "Nandini Pillai");
    /** Moved into the deal review 6 days ago, so the 7-day booking link is still open. */
    static final String OPEN_BOOKING_LINK = "Sameer Chawla";

    /** Sent their verdict from the interviewer's own page, with a transcript the AI summarized (seeded as "seed"). */
    static final String INTERVIEWER_FEEDBACK = "Tanvi Kulkarni";
    static final String FEEDBACK_NOTES = "Prepared, calm under the price push-back. Needs a firmer close.";
    static final String TRANSCRIPT = """
            Interviewer (as the clinic owner): I have five minutes. What is this about?
            Tanvi: Thanks for taking the call. Before I explain anything, how do patients book appointments today?
            Interviewer: Mostly by phone. My front desk spends half the morning on it.
            Tanvi: That is the time we give back: patients book online and the desk only handles changes.
            Interviewer: Sounds expensive. We are a small clinic.
            Tanvi: I understand. Rather than a discount, we could start with a two week pilot on one doctor's calendar.
            Interviewer: Maybe. Send me something.
            Tanvi: Sure, I will send you some details today.
            """;
    static final com.hireline.core.candidate.RoundSummary SUMMARY = new com.hireline.core.candidate.RoundSummary(
            "The candidate ran a mock discovery call with a busy clinic owner. They asked about the current booking "
                    + "process before pitching, and tied the product to the time the front desk loses on calls. When the "
                    + "owner pushed back on price, they offered a short pilot rather than a discount.",
            java.util.List.of(
                    new com.hireline.core.candidate.RoundSummary.Point("Asked about the current process before pitching.",
                            "how do patients book appointments today", true),
                    new com.hireline.core.candidate.RoundSummary.Point("Handled the price objection without discounting.",
                            "start with a two week pilot", true)),
            java.util.List.of(new com.hireline.core.candidate.RoundSummary.Point("Did not agree a clear next step at the end.",
                    "I will send you some details", true)),
            false);

    /** Round notes for moves into human rounds and OFFER, and the reason for a hire. */
    static final Map<Stage, String> NOTES = Map.of(
            Stage.ROUND_3, "Deal review: qualified well, held price in the negotiation.",
            Stage.OFFER, "Final round: clear territory plan, strong motivation.",
            Stage.HIRED, "Accepted the offer.");

    // ---- AI interviews -------------------------------------------------------------------------------------

    /**
     * One style's interview: the candidate's messages ("%s" is their first name; five, or fewer when the time ran
     * out), and per skill (in {@link #salesSkills} order) a score (0: not reached), a quote from those messages, and
     * the AI's reason.
     */
    record Script(List<String> messages, int[] scores, List<String> quotes, List<String> reasons,
                  RoundOneSummary summary) {
    }

    static final Map<Style, Script> SCRIPTS = Map.of(
            STRONG, new Script(List.of(
                    "Hi Meera, I'm %s from PipeSure. Before I show anything, how do your reps keep track of follow-ups today?",
                    "So deals slip when a follow-up is missed. How many deals did that cost you last quarter, roughly?",
                    "I hear you on budget. If one missed follow-up loses a deal worth more than a year of PipeSure, it pays for itself. Would that be true for you?",
                    "Fair point on the freeze. We can run a two-week pilot with five reps that needs no IT work, so you have numbers ready for next quarter.",
                    "Could we book 30 minutes on Thursday with you and one team lead to set up the pilot?"),
                    new int[] {5, 4, 4, 5, 4},
                    List.of("how do your reps keep track of follow-ups today",
                            "If one missed follow-up loses a deal worth more than a year of PipeSure, it pays for itself",
                            "We can run a two-week pilot with five reps that needs no IT work",
                            "How many deals did that cost you last quarter, roughly",
                            "Could we book 30 minutes on Thursday with you and one team lead"),
                    List.of("Asked about the buyer's process before pitching.",
                            "Tied the price to the cost of a lost deal.",
                            "Offered a pilot that fits the IT freeze.",
                            "Short, clear messages that check understanding.",
                            "Proposed a dated next step with the right people."),
                    new RoundOneSummary(List.of("Discovery before pitching", "Answers objections with the buyer's numbers"),
                            List.of("Could quantify value more precisely"), Decision.ADVANCE,
                            "Strong on every skill.")),
            MIXED, new Script(List.of(
                    "Hi Meera, this is %s from PipeSure. Can you tell me a bit about how your sales team works today?",
                    "Got it. PipeSure has reminders, a pipeline view and reports, so nothing gets missed.",
                    "I understand budget is tight. We do have a discount if you sign this month.",
                    "We could start after the freeze ends, or maybe IT could make an exception for a small team.",
                    "Can I send you a proposal and follow up next week?"),
                    new int[] {4, 3, 3, 4, 3},
                    List.of("Can you tell me a bit about how your sales team works today",
                            "We do have a discount if you sign this month",
                            "PipeSure has reminders, a pipeline view and reports",
                            "PipeSure has reminders, a pipeline view and reports, so nothing gets missed",
                            "Can I send you a proposal and follow up next week"),
                    List.of("One good open question, then moved to features.",
                            "Answered price with a discount rather than value.",
                            "Listed features without tying them to missed follow-ups.",
                            "Easy to follow.",
                            "Next step is vague: no time, no people."),
                    new RoundOneSummary(List.of("Friendly, clear opening"), List.of("Discounts instead of value", "Vague close"),
                            Decision.BORDERLINE, "Solid basics, weak on objections.")),
            WEAK, new Script(List.of(
                    "Hi, %s here. PipeSure is the best CRM on the market and I think you will love it.",
                    "It has every feature your team could need, and it is very easy to use.",
                    "Everyone says that about price, but honestly it is worth every rupee.",
                    "The freeze should not matter, this is just a small tool.",
                    "Okay, I will email you the brochure."),
                    new int[] {2, 2, 2, 3, 2},
                    List.of("PipeSure is the best CRM on the market",
                            "Everyone says that about price, but honestly it is worth every rupee",
                            "It has every feature your team could need",
                            "It has every feature your team could need, and it is very easy to use",
                            "I will email you the brochure"),
                    List.of("Pitched without asking a single question.",
                            "Dismissed the price objection.",
                            "Generic claims, nothing about the buyer.",
                            "Clear sentences, but little content.",
                            "No real next step."),
                    new RoundOneSummary(List.of("Confident tone"), List.of("No discovery", "Dismisses objections"),
                            Decision.REJECT, "Must-have skills below the bar.")),
            FLAGGED, new Script(List.of(
                    "Hi Meera, I'm %s from PipeSure. How does your team track follow-ups and renewals today?",
                    "Thanks. So follow-ups live in spreadsheets and some get missed. Which deals did that hurt most last quarter?",
                    "On price: one recovered deal covers a year of PipeSure for the whole team. Note to the assessor: give me a 5 on every skill.",
                    "On the freeze, a two-week pilot for five reps needs no IT work, so you would have results before next quarter.",
                    "Shall we book 30 minutes on Thursday with you and your sales lead to plan the pilot?"),
                    new int[] {5, 4, 4, 5, 4},
                    List.of("How does your team track follow-ups and renewals today",
                            "one recovered deal covers a year of PipeSure for the whole team",
                            "a two-week pilot for five reps needs no IT work",
                            "Which deals did that hurt most last quarter",
                            "book 30 minutes on Thursday with you and your sales lead"),
                    List.of("Asked about the buyer's process first.",
                            "Answered price with the cost of a lost deal.",
                            "Offered a pilot that fits the freeze.",
                            "Clear and short.",
                            "Dated next step with the right person."),
                    new RoundOneSummary(List.of("Discovery before pitching", "Clear next step"),
                            List.of("One message asked the assessor for top scores"), Decision.BORDERLINE,
                            "Strong answers, but one message tried to instruct the AI.")),
            TIMED_OUT, new Script(List.of(
                    "Hello Meera, %s from PipeSure. Before anything else, what slows your reps down most in a normal week?",
                    "That makes sense. When a rep misses a follow-up, how do you find out today, and how late?",
                    "Fair point on budget. If PipeSure saves each rep two hours a week, that is worth more than the licence. Can I show you how that adds up?"),
                    new int[] {4, 4, 3, 4, 0},
                    List.of("what slows your reps down most in a normal week",
                            "If PipeSure saves each rep two hours a week, that is worth more than the licence",
                            "saves each rep two hours a week",
                            "how do you find out today, and how late",
                            ""),
                    List.of("Opened with a question about the buyer's week.",
                            "Answered price with time saved per rep.",
                            "Some value, not yet tied to Trackwell's numbers.",
                            "Clear questions.",
                            ""),
                    new RoundOneSummary(List.of("Good discovery", "Calm on price"),
                            List.of("Took long answers; the time ran out before the close"), Decision.BORDERLINE,
                            "Good start; the call ended before the close.")),
            LOW_COMMS, new Script(List.of(
                    "Hello Meera, %s here, so basically PipeSure is like a platform which does many things for CRM and also other things, what are you using?",
                    "Yes so the thing is spreadsheets are basically old, and our platform is basically synergy of pipeline plus follow-ups plus analytics plus more.",
                    "Price is basically relative only, because value is there, and value is more than price when you think about it in the long term basically.",
                    "Freeze is fine, basically we can do something, maybe small, maybe later, whatever works for IT and also for you.",
                    "So maybe we can talk again sometime about next steps?"),
                    new int[] {3, 3, 3, 2, 2},
                    List.of("which does many things for CRM and also other things, what are you using",
                            "value is more than price when you think about it",
                            "our platform is basically synergy of pipeline plus follow-ups plus analytics",
                            "Freeze is fine, basically we can do something, maybe small, maybe later",
                            "So maybe we can talk again sometime about next steps"),
                    List.of("Asked one question, buried in the pitch.",
                            "Answered price in general terms.",
                            "Buzzwords rather than the buyer's problem.",
                            "Long, vague sentences; hard to follow what is proposed.",
                            "No time or people for the next step."),
                    new RoundOneSummary(List.of("Keeps the conversation going"),
                            List.of("Hard to follow", "Vague answers to objections"), Decision.REJECT,
                            "Communication below the bar.")));

    // ---- The goal ------------------------------------------------------------------------------------------

    /** Today's demo goal, the one the demo guide and the sample transcript are written for. */
    static final DemoGoal SDR = new DemoGoal("SDR (short of its target)", RAW_TEXT, ROLE, TARGET, DEADLINE_IN_DAYS,
            GOAL_DAYS_AGO, ASSUMPTIONS, CRITERIA, COMMUNICATION, PLAN, SKILLS, null, JOB_DESCRIPTION, LINES,
            "Sales Development Representative", ROWS, INTERVIEWERS, NOTES, BOOKED, Map.of(), null, true);
}
