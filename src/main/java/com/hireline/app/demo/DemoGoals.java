package com.hireline.app.demo;

import static com.hireline.app.demo.DemoData.Style.EXPIRED;
import static com.hireline.app.demo.DemoData.Style.FLAGGED;
import static com.hireline.app.demo.DemoData.Style.MIXED;
import static com.hireline.app.demo.DemoData.Style.PENDING;
import static com.hireline.app.demo.DemoData.Style.STRONG;
import static com.hireline.app.demo.DemoData.Style.TIMED_OUT;
import static com.hireline.app.demo.DemoData.Style.WEAK;
import static com.hireline.app.demo.DemoData.rejected;
import static com.hireline.app.demo.DemoData.row;
import static com.hireline.core.candidate.CandidateSource.APPLIED;
import static com.hireline.core.candidate.CandidateSource.UPLOAD;

import java.util.List;
import java.util.Map;
import java.util.Set;

import com.hireline.app.demo.DemoData.Row;
import com.hireline.app.demo.DemoGoal.Verdict;
import com.hireline.core.candidate.HireVerdict;
import com.hireline.core.candidate.Stage;
import com.hireline.core.goal.Intake;
import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.interview.InterviewStage;
import com.hireline.core.interview.Skill;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.Importance;
import com.hireline.core.profile.JobDescription;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundOwner;
import com.hireline.core.profile.RoundPlan;

/**
 * Three more demo goals beside the SDR one (21 Dec, from the user: "upload more goals (different kinds/possibilities)
 * so that we can better show scenarios in the demo"), each showing what the SDR goal cannot:
 * <ul>
 *   <li>{@link #ACCOUNT_EXECUTIVE}: nearly done and on track. 4 of 5 hired, one at offer, finalists with a Strong hire
 *       and a Weak hire verdict (the hiring manager's chat has finalists), and nothing for the agent to propose.</li>
 *   <li>{@link #INSIDE_SALES}: behind. Most rejects at screening lack "SaaS sales experience", so the dashboard's
 *       Biggest drop and "lower the bar" point at it (worth about one hire) and the agent proposes it with fresh
 *       invites; the AI interview in every state the SDR goal lacks: invited and not opened yet, flagged for trying
 *       to instruct the AI, and ended by the time limit before the close.</li>
 *   <li>{@link #CUSTOMER_SUCCESS}: just started. The AI's intake questions answered (one skipped) and a draft profile
 *       with its own, non-sales interview waiting for approval; no candidates.</li>
 * </ul>
 */
final class DemoGoals {

    private DemoGoals() {
    }

    static final String ACCOUNT_EXECUTIVE = "Account Executive";
    static final String INSIDE_SALES = "Inside Sales Representative";
    static final String CUSTOMER_SUCCESS = "Customer Success Manager";

    static final String COMMUNICATION = "Excellent spoken communication";
    private static final Criterion SPOKEN = new Criterion(COMMUNICATION, Importance.CRITICAL, 8,
            "They talk to customers all day. A CV cannot show it, so the AI interview checks it.");

    private static final String BORDERLINE_ADVANCE = "Borderline, nothing below 3, and the resume is strong on the"
            + " must-haves. Worth a human round.";

    // ---- Account Executive: nearly done, on track ------------------------------------------------------------

    private static DemoGoal accountExecutive() {
        List<Criterion> criteria = List.of(
                new Criterion("B2B closing experience", Importance.MUST, 9, "AEs own deals from demo to signature."),
                new Criterion("Mid-market deals (10 lakh and above)", Importance.MUST, 8,
                        "Our customers are companies of 100 to 1,000 people."),
                new Criterion("Track record against a quota", Importance.NICE, 7, "Shows they can work to targets."),
                new Criterion("SaaS product knowledge", Importance.NICE, 5, "Shortens ramp-up on our product."),
                new Criterion("CRM tools (Salesforce, HubSpot)", Importance.NICE, 4, "Forecasts come from the CRM."),
                SPOKEN);
        List<List<String>> lines = List.of(
                List.of("Closed 28 new mid-market accounts as an account executive in 2025.",
                        "Ran deals from demo to signed contract for four years.",
                        "Supported account executives on proposals and pricing.",
                        "Closed small add-on orders for existing customers."),
                List.of("Average deal size of 18 lakh across 2024 and 2025.",
                        "Closed a 45 lakh annual contract with a 600-person retailer.",
                        "Worked on a few deals above 10 lakh with a senior colleague.",
                        "Mostly sold deals between 2 and 5 lakh."),
                List.of("Reached 112% of annual quota in 2025.",
                        "President's Club two years running for beating quota.",
                        "Worked toward a shared regional target.",
                        "Tracked personal targets informally."),
                List.of("Sold a SaaS payroll platform on annual contracts.",
                        "Demoed a cloud analytics product to finance teams.",
                        "Resold software through a channel partner.",
                        "Some exposure to SaaS through a reseller role."),
                List.of("Ran the whole pipeline in Salesforce with weekly forecasts.",
                        "Managed every opportunity in HubSpot.",
                        "Used a shared tracker and sometimes Zoho CRM.",
                        "Logged calls in a spreadsheet."));
        RoundPlan plan = new RoundPlan(List.of(
                new Round("AI sales role-play", RoundOwner.AI, null, ""),
                new Round("Pitch presentation", RoundOwner.HUMAN, "Senior account executive",
                        "A 20-minute pitch to a mock buying committee, then questions on pricing and terms."),
                new Round("Final round", RoundOwner.HUMAN, "Regional head of sales",
                        "A territory plan for Mumbai mid-market, motivation, and the hiring decision.")));
        List<Row> rows = List.of(
                // Hired (4), at offer (1)
                row("Rhea Sharma", UPLOAD, 50, "YYYYY", Stage.HIRED, STRONG),
                row("Vikram Shetty", APPLIED, 48, "YYYPY", Stage.HIRED, STRONG),
                row("Ayesha Rahman", UPLOAD, 46, "YYYYP", Stage.HIRED, STRONG),
                row("Dev Malhotra", UPLOAD, 44, "YYPYY", Stage.HIRED, STRONG),
                row("Kabir Anand", APPLIED, 38, "YYYYY", Stage.OFFER, STRONG),
                // In the final round: a Strong hire and a Weak hire verdict in, one booked
                row("Maya Krishnan", UPLOAD, 30, "YYYYY", Stage.ROUND_3, STRONG),
                new Row("Sahil Kohli", APPLIED, 28, "YYPYY", false, Stage.ROUND_3, false, MIXED, BORDERLINE_ADVANCE),
                row("Priyanka Ghosh", UPLOAD, 24, "YYYYP", Stage.ROUND_3, STRONG),
                // In the pitch round (link still open), screened, applied
                row("Tara Bhatt", UPLOAD, 14, "YYYYY", Stage.ROUND_2, STRONG),
                row("Neel Parekh", APPLIED, 5, "YYYPY", Stage.SCREENED, null),
                row("Ira Chatterjee", APPLIED, 2, "YYYYN", Stage.APPLIED, null),
                // Rejected: at screening (2), after the AI interview (1), after the pitch (1)
                rejected("Omkar Patil", UPLOAD, 40, "NYYPN", Stage.APPLIED, null, "No B2B closing on the resume."),
                rejected("Fatima Sheikh", APPLIED, 20, "YPPYY", Stage.APPLIED, null, "Deal sizes mostly under 10 lakh."),
                rejected("Jay Thakkar", APPLIED, 34, "YYYPY", Stage.ROUND_1, WEAK, "Must-have skills below 3."),
                rejected("Lavanya Reddy", UPLOAD, 42, "YYYYY", Stage.ROUND_2, STRONG,
                        "Pitch presentation: no clear story for the CFO."));
        return new DemoGoal("Account Executive (nearly done)",
                "Hire 5 account executives for Mumbai mid-market sales by the end of next month.",
                ACCOUNT_EXECUTIVE, 5, 30, 60,
                List.of("Read 'mid-market' as companies with 100 to 1,000 employees.",
                        "Read 'by the end of next month' as a deadline 30 days out."),
                criteria, COMMUNICATION, plan,
                DemoData.salesSkills(criteria.get(0).name(), criteria.get(1).name(), criteria.get(3).name(),
                        COMMUNICATION, criteria.get(2).name()),
                null,
                new JobDescription("Own mid-market deals in Mumbai from the first demo to the signed contract. You"
                        + " will work leads from our SDR team, run demos for buying committees and negotiate annual"
                        + " contracts.",
                        List.of("Run demos for buying committees of 3 to 6 people",
                                "Negotiate annual contracts with finance and procurement",
                                "Forecast your pipeline every week in the CRM"),
                        List.of("Experience closing B2B deals end to end",
                                "Deals of 10 lakh and above with mid-market companies",
                                "Clear, confident spoken communication")),
                lines, "Account Executive", rows,
                Map.of(Stage.ROUND_2, "Arjun Bhatia", Stage.ROUND_3, "Rohan Kapoor"),
                Map.of(Stage.ROUND_3, "Pitch presentation: clear story, handled the CFO's questions.",
                        Stage.OFFER, "Final round: strong Mumbai territory plan.",
                        Stage.HIRED, "Accepted the offer."),
                Set.of("Priyanka Ghosh"),
                Map.of("Maya Krishnan", new Verdict(HireVerdict.STRONG_HIRE,
                                "Sharp territory plan with named accounts. Ready to start."),
                        "Sahil Kohli", new Verdict(HireVerdict.WEAK_HIRE,
                                "Good energy, but the plan leaned on discounts. Would need coaching on pricing.")),
                null, true);
    }

    // ---- Inside Sales: behind, one must-have screens most people out ------------------------------------------

    private static DemoGoal insideSales() {
        List<Criterion> criteria = List.of(
                new Criterion("Inside sales or telesales experience", Importance.MUST, 9,
                        "The whole job is selling by phone and video."),
                new Criterion("SaaS sales experience", Importance.MUST, 8, "The manager asked for people who sold SaaS."),
                new Criterion("Track record against a quota", Importance.NICE, 6, "Shows they can work to targets."),
                new Criterion("Lead qualification (BANT or similar)", Importance.NICE, 5,
                        "They qualify leads before handing over."),
                new Criterion("CRM tools (Salesforce, HubSpot, Zoho)", Importance.NICE, 4, "Every call is logged."),
                SPOKEN);
        List<List<String>> lines = List.of(
                List.of("Two years of inside sales, 80 calls a day to small businesses.",
                        "Telesales executive selling broadband plans to offices.",
                        "Handled inbound customer calls at a contact centre.",
                        "Made occasional sales calls alongside support work."),
                List.of("Sold a SaaS billing product to small clinics on monthly plans.",
                        "Sold subscriptions of a cloud accounting tool to retailers.",
                        "Sold software add-ons with hardware bundles.",
                        "Upsold app subscriptions to existing customers."),
                List.of("Beat the monthly call-to-demo target 10 months out of 12.",
                        "Reached 108% of quarterly quota in 2025.",
                        "Worked toward a shared team target.",
                        "Had informal weekly call targets."),
                List.of("Qualified every lead on budget, authority, need and timing before handover.",
                        "Scored inbound leads with BANT in the CRM.",
                        "Asked leads a few standard questions before passing them on.",
                        "Sorted leads by company size."),
                List.of("Logged every call and next step in Zoho CRM.",
                        "Managed a pipeline of 120 leads in HubSpot.",
                        "Used a shared spreadsheet for leads.",
                        "Some use of Salesforce for contact lists."));
        RoundPlan plan = new RoundPlan(List.of(
                new Round("AI sales role-play", RoundOwner.AI, null, ""),
                new Round("Call review", RoundOwner.HUMAN, "Senior SDR",
                        "Listens to two mock calls with the candidate and coaches one; checks how they take feedback."),
                new Round("Final round", RoundOwner.HUMAN, "Regional head of sales",
                        "Motivation, fit with the new Delhi team, and the hiring decision.")));
        String noSaas = "No SaaS sales on the resume.";
        List<Row> rows = List.of(
                // Hired (1), final round (1, booked), call review (one link open, one expired)
                row("Rajat Khanna", APPLIED, 26, "YYYYY", Stage.HIRED, STRONG),
                row("Simran Kaur", UPLOAD, 22, "YYYYP", Stage.ROUND_3, STRONG),
                row("Aman Verma", APPLIED, 15, "YYYPY", Stage.ROUND_2, STRONG),
                new Row("Pallavi Singh", UPLOAD, 19, "YPYYY", false, Stage.ROUND_2, false, MIXED, BORDERLINE_ADVANCE),
                // In the AI interview: every state
                row("Nisha Malik", UPLOAD, 9, "YYYYY", Stage.ROUND_1, PENDING),
                row("Deepak Rawat", APPLIED, 21, "YYYPY", Stage.ROUND_1, EXPIRED),
                row("Sonal Jain", UPLOAD, 20, "YYYYP", Stage.ROUND_1, EXPIRED),
                row("Kunal Bansal", APPLIED, 12, "YYYYY", Stage.ROUND_1, FLAGGED),
                row("Ritika Sood", UPLOAD, 11, "YYPYY", Stage.ROUND_1, TIMED_OUT),
                row("Mohit Sharma", UPLOAD, 10, "YPYYY", Stage.ROUND_1, WEAK),
                row("Tanya Goel", APPLIED, 8, "YYYYP", Stage.ROUND_1, MIXED),
                // Screened (1), applied (3): one lacks SaaS only, one most must-haves
                row("Varun Saini", APPLIED, 4, "YYYYY", Stage.SCREENED, null),
                row("Anjali Negi", APPLIED, 2, "YNYYY", Stage.APPLIED, null),
                row("Harpreet Gill", UPLOAD, 1, "YYYPY", Stage.APPLIED, null),
                row("Sumit Dhillon", APPLIED, 1, "NPNPN", Stage.APPLIED, null),
                // Rejected at screening: six for SaaS alone (they would meet the bar without it), two for most must-haves
                rejected("Arjun Mehra", UPLOAD, 25, "YNYYY", Stage.APPLIED, null, noSaas),
                rejected("Pooja Sethi", APPLIED, 23, "YPYYY", Stage.APPLIED, null,
                        "SaaS only partial: software add-ons with hardware."),
                rejected("Rahul Tyagi", APPLIED, 20, "YNYYY", Stage.APPLIED, null, noSaas),
                rejected("Megha Bedi", UPLOAD, 17, "YPYYY", Stage.APPLIED, null, "SaaS only partial: app upsells."),
                rejected("Irfan Ali", APPLIED, 14, "YNYYY", Stage.APPLIED, null, noSaas),
                rejected("Shalini Dutta", UPLOAD, 7, "YNYYY", Stage.APPLIED, null, noSaas),
                rejected("Gaurav Tandon", APPLIED, 16, "NNPNP", Stage.APPLIED, null, "Missing most must-haves."),
                rejected("Komal Jindal", UPLOAD, 5, "PNNPN", Stage.APPLIED, null, "Missing most must-haves."),
                // Rejected after the AI interview (1)
                rejected("Vishal Arya", APPLIED, 18, "YYYPY", Stage.ROUND_1, WEAK, "Must-have skills below 3."));
        return new DemoGoal("Inside Sales (behind)",
                "Hire 15 inside sales reps for the new Delhi office within two months. They should have sold SaaS before.",
                INSIDE_SALES, 15, 32, 28,
                List.of("Read 'inside sales' as selling by phone and video, not field visits.",
                        "Read 'should have sold SaaS before' as a must-have."),
                criteria, COMMUNICATION, plan,
                DemoData.salesSkills(criteria.get(0).name(), criteria.get(1).name(), criteria.get(3).name(),
                        COMMUNICATION, criteria.get(2).name()),
                null,
                new JobDescription("Sell our clinic booking software by phone and video from the new Delhi office."
                        + " You will call clinics that asked for a demo, qualify them and book a trial.",
                        List.of("Call 60 to 80 clinics a day from inbound and trial leads",
                                "Qualify each lead and book a trial or a demo",
                                "Log every call and next step in the CRM"),
                        List.of("Inside sales or telesales experience",
                                "Experience selling SaaS on subscriptions",
                                "Clear spoken communication on the phone")),
                lines, "Inside Sales Representative", rows,
                Map.of(Stage.ROUND_2, "Ishaan Malhotra", Stage.ROUND_3, "Rohan Kapoor"),
                Map.of(Stage.ROUND_3, "Call review: good discovery, took coaching well.",
                        Stage.OFFER, "Final round: motivated, clear about the Delhi role.",
                        Stage.HIRED, "Accepted the offer."),
                Set.of("Simran Kaur"), Map.of(), null, true);
    }

    // ---- Customer Success: just started, a draft waiting for approval ----------------------------------------

    private static DemoGoal customerSuccess() {
        List<Criterion> criteria = List.of(
                new Criterion("Customer success or account management for B2B customers", Importance.MUST, 9,
                        "They own the relationship with each clinic after the sale."),
                new Criterion("Renewals or churn reduction results", Importance.MUST, 8,
                        "The manager said churn is the main number they are measured on."),
                new Criterion("SaaS onboarding experience", Importance.NICE, 6, "Most churn starts with a slow start."),
                new Criterion("Support or CRM tools (Zendesk, Freshdesk, HubSpot)", Importance.NICE, 4,
                        "Assumed: the question about tools was skipped."),
                new Criterion(COMMUNICATION, Importance.CRITICAL, 8,
                        "They calm upset customers on calls. A CV cannot show it, so the AI interview checks it."));
        List<Skill> skills = List.of(
                new Skill("Listening and diagnosis", Importance.MUST,
                        "Asks what happened and how it affected the clinic before offering a fix.",
                        InterviewStage.OPENING, criteria.get(0).name()),
                new Skill("Handling the cancellation risk", Importance.MUST,
                        "Acknowledges the frustration and gives concrete reasons to stay, tied to the clinic.",
                        InterviewStage.CHALLENGE_1, criteria.get(1).name()),
                new Skill("Clarity of communication", Importance.MUST,
                        "Calm, clear, easy to follow; checks understanding.", null, COMMUNICATION),
                new Skill("Agreeing next steps", Importance.NICE,
                        "Proposes a concrete fix and a follow-up with a date, as a good onboarding plan would.",
                        InterviewStage.CLOSE, criteria.get(2).name()));
        InterviewSpec spec = new InterviewSpec(null, "Customer call role-play", "Anil", "customer",
                "You are Dr. Anil Rao, owner of a three-doctor dental clinic in Bengaluru. You have used Medibook, an"
                        + " online booking tool, for eight months. Last month two patients were booked into the same"
                        + " slot and your front desk is unhappy. Your renewal is due in six weeks and you are thinking"
                        + " of cancelling. You are polite but frustrated, and you want to know what will change.",
                "You are a customer success manager at Medibook, online appointment booking for clinics. Dr. Anil"
                        + " Rao, a dental clinic owner and a customer for eight months, asked for this call after two"
                        + " double bookings last month. His renewal is in six weeks. Find out what happened, keep him"
                        + " as a customer, and agree on next steps.",
                "Hello, this is Anil Rao. I asked for this call because, frankly, I am not happy with Medibook right now.",
                skills,
                Map.of(InterviewStage.EXPLORE, "Explain the double bookings only if asked what happened: two patients"
                                + " got the same slot after a doctor changed her hours. Say the front desk is losing"
                                + " trust in the tool.",
                        InterviewStage.CHALLENGE_1, "Say you are thinking of cancelling at renewal and going back to a"
                                + " paper diary. Ask why you should stay.",
                        InterviewStage.CHALLENGE_2, "Ask for a discount on the renewal to make up for the trouble.",
                        InterviewStage.CLOSE, "React to what the customer success manager proposes. If they offer a"
                                + " clear next step with a time, agree. If not, say you will decide at renewal."),
                Map.of(InterviewStage.EXPLORE, "Sorry, can you tell me what you are going to do about it?",
                        InterviewStage.CHALLENGE_1, "Honestly, I am thinking of cancelling at renewal and going back to"
                                + " a paper diary. Why should I stay?",
                        InterviewStage.CHALLENGE_2, "If I stay, I would expect a discount on the renewal for all this"
                                + " trouble.",
                        InterviewStage.CLOSE, "Alright. So what happens next?"));
        RoundPlan plan = new RoundPlan(List.of(
                new Round("AI customer call role-play", RoundOwner.AI, null, ""),
                new Round("Account review", RoundOwner.HUMAN, "Sales operations lead",
                        "Walks through a struggling clinic account and builds a plan to keep it."),
                new Round("Final round", RoundOwner.HUMAN, "Regional head of sales",
                        "Motivation, judgement on renewals, and the hiring decision.")));
        Intake intake = new Intake(List.of(
                new Intake.Question("How many clinic accounts would each customer success manager look after?",
                        "Sets the seniority and the workload the role must handle.",
                        "About 80 small clinics each, mostly on monthly plans."),
                new Intake.Question("Are renewals or upsell part of their target, or only keeping customers?",
                        "Decides whether commercial results are a must-have.",
                        "Renewals yes, upsell is a bonus. The main number is churn."),
                new Intake.Question("Which tools will they use every day?",
                        "Tells me which tool experience to ask for.", null),
                new Intake.Question("Do they need to visit clinics in person?",
                        "Field visits change who can do the job.",
                        "Rarely. Mostly calls and video, sometimes a visit for a large chain.")),
                DemoData.SEED, DemoData.SEED);
        return new DemoGoal("Customer Success (just started)",
                "Hire 3 customer success managers to look after our clinic accounts in Bengaluru.",
                CUSTOMER_SUCCESS, 3, 60, 2,
                List.of("Read 'look after our clinic accounts' as onboarding, renewals and keeping customers.",
                        "No deadline was given: assumed 60 days.",
                        "You skipped the question about tools: support and CRM tools are a nice-to-have."),
                criteria, COMMUNICATION, plan, skills, spec,
                new JobDescription("Look after our clinic customers in Bengaluru after the sale: get them started,"
                        + " keep them happy and renew them. You will own about 80 clinic accounts.",
                        List.of("Onboard new clinics in their first 30 days",
                                "Call clinics at risk of leaving and agree a plan with them",
                                "Run renewals and flag upsell chances to sales"),
                        List.of("Customer success or account management for business customers",
                                "Results on renewals or churn",
                                "Calm, clear spoken communication")),
                List.of(), "Customer Success Manager", List.of(), Map.of(), Map.of(), Set.of(), Map.of(), intake, false);
    }

    /** In seed order: the SDR goal first, so its id is the lowest. Last in the class: it needs the fields above. */
    static final List<DemoGoal> ALL = List.of(DemoData.SDR, accountExecutive(), insideSales(), customerSuccess());
}
