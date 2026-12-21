package com.hireline.app.agent;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.hireline.app.pipeline.BarRelaxation;
import com.hireline.app.pipeline.DropReport;
import com.hireline.app.pipeline.PipelineForecast;
import com.hireline.core.agent.AgentAction;
import com.hireline.core.agent.AgentCall;
import com.hireline.core.candidate.Stage;
import com.hireline.core.pipeline.BiggestDrop;
import com.hireline.core.pipeline.Funnel;
import com.hireline.core.port.AgentRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.InterviewRepository;

/**
 * The agent's fixed tools for one run. Read tools hand out option ids (R1, E1, …); propose only accepts an id
 * handed out in this run, so the AI can never name a candidate or a criterion itself. Results go back to the AI
 * as JSON data. No candidate name or resume text is ever in a result: candidates are option ids and numbers.
 */
class AgentTools {

    /** What an option id stands for, kept by code. */
    private sealed interface Option permits Relax, Reminder {
    }

    private record Relax(BarRelaxation.Suggestion suggestion) implements Option {
    }

    private record Reminder(long candidateId, long daysSinceExpiry) implements Option {
    }

    private final long runId;
    private final long goalId;
    private final PipelineForecast pipeline;
    private final BarRelaxation barRelaxation;
    private final DropReport drops;
    private final InterviewRepository interviews;
    private final CandidateRepository candidates;
    private final AgentRepository agent;
    private final ObjectMapper json;
    private final Instant now;

    /** An option and the step its read tool first handed it out in. */
    private record Handed(Option option, int step) {
    }

    private final Map<String, Handed> options = new LinkedHashMap<>();
    private int step;
    private int proposals;
    private int refusedProposals;
    private String summary;
    private boolean finished;

    AgentTools(long runId, long goalId, PipelineForecast pipeline, BarRelaxation barRelaxation, DropReport drops,
               InterviewRepository interviews, CandidateRepository candidates, AgentRepository agent,
               ObjectMapper json, Instant now) {
        this.drops = drops;
        this.runId = runId;
        this.goalId = goalId;
        this.pipeline = pipeline;
        this.barRelaxation = barRelaxation;
        this.interviews = interviews;
        this.candidates = candidates;
        this.agent = agent;
        this.json = json;
        this.now = now;
    }

    boolean finished() {
        return finished;
    }

    String summary() {
        return summary;
    }

    int proposals() {
        return proposals;
    }

    /** Proposals code refused in this run: the AI's summary may still describe them, so the page says so. */
    int refusedProposals() {
        return refusedProposals;
    }

    private ObjectNode counted(ObjectNode result) {
        if (result.has("refused")) {
            refusedProposals++;
        }
        return result;
    }

    /** Runs one call of {@code step}. */
    ObjectNode run(AgentCall call, int step) {
        this.step = step;
        return switch (call.tool()) {
            case AgentCall.GET_FORECAST -> forecast();
            case AgentCall.GET_RELAX_OPTIONS -> relaxOptions();
            case AgentCall.GET_EXPIRED_INVITES -> expiredInvites();
            case AgentCall.GET_BIGGEST_DROP -> biggestDrop();
            case AgentCall.PROPOSE -> counted(propose(call.option(), call.why()));
            case AgentCall.FINISH -> finish(call.summary());
            default -> refused("Unknown tool."); // the reader already refuses these
        };
    }

    /**
     * The dashboard's "Biggest drop" card as data (DropReport): where, why, and the kind of fix. It hands out no
     * option: a fix is proposed with an id from get_relax_options or get_expired_invites, as before.
     */
    private ObjectNode biggestDrop() {
        return drops.forGoal(goalId).map(d -> {
            if (d.healthy()) { // as the card says it (code review): no step to call a drop
                return json.createObjectNode().put("none", "No big drop: every step moves at least "
                        + Math.round(BiggestDrop.HEALTHY * 100) + "% of people on; the lowest is " + d.where() + " at "
                        + Math.round(d.rate() * 100) + "%.");
            }
            ObjectNode out = json.createObjectNode()
                    .put("where", d.where())
                    .put("moved_on_percent", Math.round(d.rate() * 100))
                    .put("decisions", d.decisions())
                    .put("why", d.why())
                    .put("fix", d.fix())
                    .put("fix_kind", d.fixKind().name().toLowerCase(java.util.Locale.ROOT));
            if (d.criterion() != null) {
                out.put("criterion", d.criterion());
            }
            return out;
        }).orElseGet(() -> json.createObjectNode().put("none", "Not enough decisions yet to say where people drop."));
    }

    private ObjectNode forecast() {
        return pipeline.forecast(goalId).map(f -> {
            Funnel.Forecast fc = f.forecast();
            ObjectNode out = json.createObjectNode()
                    .put("role", f.goal().role())
                    .put("target_hires", fc.target())
                    .put("hired", fc.hired())
                    .put("expected_hires", round(fc.expectedHires()))
                    .put("short_by", fc.shortBy())
                    .put("steps", fc.steps().size())
                    .put("steps_with_assumed_rates", (int) fc.steps().stream().filter(s -> !s.measured()).count());
            if (fc.isShort() && fc.blockedAt().isEmpty()) {
                out.put("more_applicants_needed", fc.neededAt().get(Stage.APPLIED));
                out.put("more_screened_needed", fc.neededAt().get(Stage.SCREENED));
            }
            fc.blockedAt().ifPresent(b -> out.put("nobody_passed_yet", f.label(b.from()) + " → " + f.label(b.to())));
            ArrayNode people = out.putArray("people_by_stage");
            fc.rows().forEach(row -> people.addObject().put("stage", f.label(row.stage())).put("people", row.count()));
            return out;
        }).orElseGet(() -> refused("This goal has no approved profile yet, so there is no forecast."));
    }

    private ObjectNode relaxOptions() {
        ObjectNode out = json.createObjectNode();
        ArrayNode list = out.putArray("options");
        List<BarRelaxation.Suggestion> suggestions = barRelaxation.suggest(goalId);
        for (int i = 0; i < suggestions.size(); i++) {
            BarRelaxation.Suggestion s = suggestions.get(i);
            String id = "R" + (i + 1);
            hand(id, new Relax(s));
            list.addObject().put("option", id).put("make_nice_to_have", s.criterion())
                    .put("added_people", s.addedPeople()).put("of_them_rejected_at_screening", s.fromRejected())
                    .put("added_expected_hires", round(s.addedHires()));
        }
        return out;
    }

    private ObjectNode expiredInvites() {
        ObjectNode out = json.createObjectNode();
        ArrayNode list = out.putArray("options");
        List<InterviewRepository.ExpiredInvite> expired = interviews.expiredUnopened(goalId);
        for (int i = 0; i < expired.size(); i++) {
            InterviewRepository.ExpiredInvite e = expired.get(i);
            String id = "E" + (i + 1);
            long days = Math.max(0, Duration.between(e.expiredAt(), now).toDays());
            hand(id, new Reminder(e.candidateId(), days));
            list.addObject().put("option", id).put("days_since_link_expired", days);
        }
        return out;
    }

    /** A re-read keeps the step an unchanged option was first handed out in; a changed one counts as new. */
    private void hand(String id, Option option) {
        Handed before = options.get(id);
        if (before == null || !before.option().equals(option)) {
            options.put(id, new Handed(option, step));
        }
    }

    private ObjectNode propose(String optionId, String why) {
        Handed handed = optionId == null ? null : options.get(optionId);
        if (handed == null) {
            return refused("Unknown option '" + optionId + "'. Propose only an option id a get_ tool gave you in this run.");
        }
        if (handed.step() == step) {
            // Its numbers reach the AI only in the next step: a "why" written now would not be based on them.
            return refused("Option '" + optionId + "' was read in this same answer, so you have not seen its numbers yet."
                    + " Propose it in the next step, after reading the result.");
        }
        Option option = handed.option();
        if (proposals >= AgentCall.MAX_PROPOSALS) {
            return refused("The limit of " + AgentCall.MAX_PROPOSALS + " proposals per run is reached.");
        }
        if (why.length() > AgentCall.MAX_WHY) {
            return refused("'why' is over " + AgentCall.MAX_WHY + " characters. Say it shorter.");
        }
        AgentAction.Proposal proposal = switch (option) {
            case Relax r -> new AgentAction.Proposal(AgentAction.Kind.RELAX_MUST_HAVE, r.suggestion().criterion(), null,
                    relaxWhat(r.suggestion()), why);
            case Reminder r -> new AgentAction.Proposal(AgentAction.Kind.INVITE_REMINDER, null, r.candidateId(),
                    reminderWhat(r), why);
        };
        Optional<AgentAction> saved = agent.propose(runId, goalId, proposal);
        if (saved.isEmpty()) {
            return refused("Already proposed and waiting for the recruiter.");
        }
        proposals++;
        return json.createObjectNode().put("proposed", optionId);
    }

    private ObjectNode finish(String text) {
        finished = true;
        summary = text == null ? null : text.length() > AgentCall.MAX_SUMMARY ? text.substring(0, AgentCall.MAX_SUMMARY) : text;
        return json.createObjectNode().put("finished", true);
    }

    private static String relaxWhat(BarRelaxation.Suggestion s) {
        return String.format(Locale.ROOT, "Start a profile draft with “%s” as a nice-to-have: about +%d %s, +%.1f expected hires."
                        + " You approve the draft on the goal page.", s.criterion(), s.addedPeople(),
                s.addedPeople() == 1 ? "candidate" : "candidates", s.addedHires());
    }

    private String reminderWhat(Reminder r) {
        String name = candidates.find(r.candidateId()).map(c -> c.name()).orElse("candidate " + r.candidateId());
        String when = r.daysSinceExpiry() == 0 ? "today" : r.daysSinceExpiry() == 1 ? "1 day ago" : r.daysSinceExpiry() + " days ago";
        return "Send " + name + " a new AI interview invite: their last link expired unopened " + when + ".";
    }

    private ObjectNode refused(String reason) {
        return json.createObjectNode().put("refused", reason);
    }

    private static double round(double value) {
        return Math.round(value * 10) / 10.0;
    }
}
