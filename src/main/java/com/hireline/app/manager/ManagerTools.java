package com.hireline.app.manager;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.hireline.app.goal.RoundPlans;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.RoundFeedback;
import com.hireline.core.candidate.Stage;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.ScoringStatus;
import com.hireline.core.interview.SkillScore;
import com.hireline.core.manager.ManagerCall;
import com.hireline.core.manager.ManagerDecision;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.ManagerRepository;
import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.port.RoundFeedbackRepository;
import com.hireline.core.profile.Importance;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.resume.ResumeFact;
import com.hireline.core.scoring.RankedCandidate;

/**
 * The assistant's fixed tools for one answer. Read tools hand out candidate handles (C1, C2, …); explain and propose
 * take only a handle handed out in this answer, so the AI never picks a candidate by itself. Results are JSON data
 * with what a hiring manager may see: name, stage, resume score and which requirements the resume showed (with
 * verified quotes), the AI interview's decision and counted skills, interviewers' verdicts. Never an email address,
 * resume text, the recruiter's reasons or notes, interviewer notes or transcripts.
 */
class ManagerTools {

    private final long goalId;
    private final long turnId;
    private final String managerMessage;
    private final CandidateRepository candidates;
    private final RoleProfileRepository profiles;
    private final ResumeFactRepository facts;
    private final InterviewRepository interviews;
    private final RoundFeedbackRepository feedback;
    private final ManagerRepository manager;
    private final RoundPlans roundPlans;
    private final Finalists finalists;
    private final ObjectMapper json;
    /** Read once per answer, when a tool first needs it. */
    private Finalists.Pool pool;

    private static final int PAGE = 500;

    private final Map<String, Long> handles = new LinkedHashMap<>();
    /** The step each handle was handed out in: a proposal takes only one the AI saw in an earlier step. */
    private final Map<String, Integer> handedOutIn = new LinkedHashMap<>();
    private int step;
    private int proposals;
    private int refusedProposals;
    private String reply;

    ManagerTools(long goalId, long turnId, String managerMessage, CandidateRepository candidates,
                 RoleProfileRepository profiles, ResumeFactRepository facts, InterviewRepository interviews,
                 RoundFeedbackRepository feedback, ManagerRepository manager, RoundPlans roundPlans, Finalists finalists,
                 ObjectMapper json) {
        this.roundPlans = roundPlans;
        this.finalists = finalists;
        this.goalId = goalId;
        this.turnId = turnId;
        this.managerMessage = managerMessage;
        this.candidates = candidates;
        this.profiles = profiles;
        this.facts = facts;
        this.interviews = interviews;
        this.feedback = feedback;
        this.manager = manager;
        this.json = json;
    }

    String reply() {
        return reply;
    }

    void startStep(int step) {
        this.step = step;
    }

    void dropReply() {
        reply = null;
    }

    /** Everyone whose data a tool returned in this answer. */
    java.util.Collection<Long> seen() {
        return List.copyOf(handles.values());
    }

    int proposals() {
        return proposals;
    }

    /** Proposals code refused in this answer: the AI's reply may still speak of them, so code says none was saved. */
    int refusedProposals() {
        return refusedProposals;
    }

    private JsonNode counted(JsonNode result) {
        if (result.has("error")) {
            refusedProposals++;
        }
        return result;
    }

    JsonNode run(ManagerCall call) {
        return switch (call.tool()) {
            case ManagerCall.LIST -> list(call.stage(), call.limit(), call.text());
            case ManagerCall.EXPLAIN -> explain(call.candidate());
            case ManagerCall.PROPOSE -> counted(propose(call));
            case ManagerCall.REPLY -> reply(call.text());
            default -> error("unknown tool");
        };
    }

    private Finalists.Pool pool() {
        if (pool == null) {
            pool = finalists.of(goalId);
        }
        return pool;
    }

    /**
     * Ranked as on the goal page (all must-haves first, then score); everyone still in the process, so the manager
     * can ask about anyone. Each row says whether they are a finalist (the only ones the manager decides on); stage
     * "finalists" keeps only those.
     */
    private JsonNode list(String stage, Integer limit, String name) {
        int max = limit == null || limit < 1 ? ManagerCall.MAX_LIST : Math.min(limit, ManagerCall.MAX_LIST);
        RoleProfile profile = profiles.findLatestApproved(goalId).orElse(null);
        ArrayNode out = json.createArrayNode();
        // Page through the ranking until enough match: on a big goal the people in a later round may rank low.
        for (int offset = 0; out.size() < max; offset += PAGE) {
            List<RankedCandidate> page = profile == null
                    ? candidates.findByGoal(goalId).stream().sorted(Comparator.comparing(Candidate::id))
                            .map(c -> new RankedCandidate(c, null)).toList()
                    : candidates.findRanked(goalId, profile.version(), PAGE, offset);
            for (RankedCandidate r : page) {
                boolean wanted = isFinalistsFilter(stage) ? pool().contains(r.candidate().id())
                        : stageMatches(r.candidate().stage(), stage);
                if (out.size() < max && ManagerDecision.decidable(r.candidate().stage())
                        && wanted && nameMatches(r.candidate().name(), name)) {
                    out.add(summary(r));
                }
            }
            if (profile == null || page.size() < PAGE) {
                break;
            }
        }
        ObjectNode result = json.createObjectNode();
        result.set("candidates", out);
        result.put("finalists", pool().ids().size()).put("hires_left", pool().hiresLeft());
        // The rounds by name and who runs them, so "my round" can be found (from the approved plan).
        if (profile != null) {
            ArrayNode rounds = result.putArray("rounds");
            var plan = roundPlans.inUse(profile).plan();
            for (int n = 1; n <= plan.size(); n++) {
                var round = plan.round(n);
                rounds.addObject().put("stage", n == 1 ? "Round 1 (AI interview)" : "Round " + n).put("name", round.name())
                        .put("run_by", round.ownerRole() == null ? round.owner().name() : round.ownerRole());
            }
        }
        result.put("note", "Ranked: everyone with all must-haves first, then by resume score. Handles are for this answer"
                + " only. Only finalists (last round done, its feedback in) can be shortlisted or passed on.");
        return result;
    }

    private ObjectNode summary(RankedCandidate r) {
        Candidate c = r.candidate();
        ObjectNode row = json.createObjectNode().put("handle", handle(c.id())).put("name", c.name()).put("stage", stage(c.stage()))
                .put("finalist", pool().contains(c.id()));
        if (r.score() != null) {
            row.put("resume_score", Math.round(r.score().score() * 10) / 10.0).put("all_must_haves", r.score().mustHavesMet());
        }
        latestInterview(c.id()).ifPresent(i -> row.put("ai_interview", i.decision() == null ? "scored" : i.decision().name()));
        ArrayNode verdicts = row.putArray("interviewer_verdicts");
        verdicts(c.id()).forEach((round, verdict) -> verdicts.addObject().put("round", round).put("verdict", verdict));
        manager.standing(c.id()).ifPresent(d -> row.put("your_decision", d.decision().name().toLowerCase(Locale.ROOT)));
        return row;
    }

    private JsonNode explain(String handle) {
        Candidate c = candidate(handle);
        if (c == null) {
            return error("unknown candidate " + handle + ": use a handle from list_candidates in this answer");
        }
        ObjectNode out = json.createObjectNode().put("handle", handle).put("name", c.name()).put("stage", stage(c.stage()));
        RoleProfile profile = profiles.findLatestApproved(goalId).orElse(null);
        ArrayNode resume = out.putArray("resume");
        if (profile != null) {
            Map<String, ResumeFact> byCriterion = new LinkedHashMap<>();
            facts.findByCandidate(c.id()).forEach(f -> byCriterion.putIfAbsent(f.criterion(), f));
            profile.criteria().forEach(criterion -> {
                ResumeFact f = byCriterion.get(criterion.name());
                ObjectNode line = resume.addObject().put("requirement", criterion.name())
                        .put("importance", criterion.importance().name().toLowerCase(Locale.ROOT));
                if (criterion.importance() == Importance.CRITICAL) {
                    line.put("shown", "checked in the interview, not from a CV"); // never "missing" (CriticalToHire)
                } else if (f == null) {
                    line.put("shown", "not checked");
                } else {
                    // As scoring counts it: a NO needs no quote; a YES or PARTIAL whose quote was not found is unverified.
                    line.put("shown", f.isTrusted() ? f.match().name().toLowerCase(Locale.ROOT) : "unverified");
                    if (f.quoteVerified() && f.evidenceQuote() != null) {
                        line.put("evidence", f.evidenceQuote());
                    }
                }
            });
        }
        latestInterview(c.id()).ifPresent(i -> {
            ObjectNode ai = out.putObject("ai_interview");
            ai.put("decision", i.decision() == null ? null : i.decision().name());
            ArrayNode skills = ai.putArray("skills");
            for (SkillScore s : i.skillScores()) {
                ObjectNode skill = skills.addObject().put("skill", s.skill());
                if (s.notReached()) {
                    skill.put("result", "not reached");
                } else if (s.countedScore() == null) {
                    skill.put("result", "unverified");
                } else {
                    skill.put("score", s.countedScore());
                    if (s.quoteVerified() && s.quote() != null) {
                        skill.put("quote", s.quote());
                    }
                }
            }
        });
        ArrayNode verdicts = out.putArray("interviewer_verdicts");
        verdicts(c.id()).forEach((round, verdict) -> verdicts.addObject().put("round", round).put("verdict", verdict));
        return out;
    }

    private JsonNode propose(ManagerCall call) {
        Candidate c = candidate(call.candidate());
        if (c == null) {
            return error("unknown candidate " + call.candidate() + ": use a handle from list_candidates in this answer");
        }
        if (handedOutIn.get(call.candidate()) == step) {
            return error("propose in a later step, after you have seen who " + call.candidate() + " is");
        }
        if (proposals >= ManagerCall.MAX_PROPOSALS) {
            return error("at most " + ManagerCall.MAX_PROPOSALS + " proposals per answer");
        }
        ManagerDecision.Kind kind = switch (call.decision()) {
            case "shortlist" -> ManagerDecision.Kind.SHORTLIST;
            case "pass" -> ManagerDecision.Kind.PASS;
            default -> null;
        };
        if (kind == null) {
            return error("decision is shortlist or pass");
        }
        if (!ManagerDecision.decidable(c.stage())) {
            return error(c.name() + " is " + stage(c.stage()) + ": no decision to make");
        }
        if (!pool().contains(c.id())) {
            return error(c.name() + " is not a finalist yet (" + stage(c.stage()) + "): the manager decides only on people"
                    + " who finished their last round with its feedback in. Answer their question and say "
                    + c.name() + " is not ready for a decision.");
        }
        String reason = call.reason() == null ? "" : call.reason().strip();
        if (!reason.isEmpty() && !ManagerCall.ownWords(reason, managerMessage)) {
            return error("the reason must be the manager's own words from their message; leave it empty and they will type it");
        }
        var current = manager.standing(c.id());
        if (current.isPresent() && current.get().decision() == kind) {
            return error("the manager already " + kind.verb() + " " + c.name() + "; the recruiter has it");
        }
        manager.markMovedStale(goalId); // a waiting one for someone who moved no longer blocks a new one
        var saved = manager.propose(goalId, c.id(), turnId, kind, reason.isEmpty() ? null : reason, c.stage());
        if (saved.isEmpty()) {
            return error("a proposal for " + c.name() + " is already waiting: the manager confirms or dismisses it first");
        }
        proposals++;
        return json.createObjectNode().put("ok", true)
                .put("note", "Proposed. The manager confirms it on the page; nothing happens until they do. The page tells them.");
    }

    /** The manager never sees a handle: they change between answers. Each one in the reply becomes the name. */
    private JsonNode reply(String text) {
        String t = java.util.regex.Pattern.compile("\\bC(\\d+)\\b").matcher(text.strip()).replaceAll(m -> {
            Candidate c = candidate("C" + m.group(1));
            return java.util.regex.Matcher.quoteReplacement(c == null ? m.group() : c.name());
        });
        t = t.replace("\u0000", "");
        reply = t.length() > ManagerCall.MAX_REPLY ? t.substring(0, ManagerCall.MAX_REPLY) + "…" : t;
        return json.createObjectNode().put("ok", true);
    }

    private String handle(long candidateId) {
        for (var e : handles.entrySet()) {
            if (e.getValue() == candidateId) {
                return e.getKey();
            }
        }
        String h = "C" + (handles.size() + 1);
        handles.put(h, candidateId);
        handedOutIn.put(h, step);
        return h;
    }

    private Candidate candidate(String handle) {
        Long id = handle == null ? null : handles.get(handle);
        return id == null ? null : candidates.find(id).filter(c -> c.goalId() == goalId).orElse(null);
    }

    /** The newest interview, if it is scored: after a re-invite an older result no longer counts (as on the candidate page). */
    private Optional<Interview> latestInterview(long candidateId) {
        return interviews.findByCandidate(candidateId).stream().max(Comparator.comparingLong(Interview::id))
                .filter(i -> i.scoringStatus() == ScoringStatus.DONE);
    }

    /** The interviewer's verdict per round (newest), never their notes or transcript, nor a recruiter's note. */
    private Map<Integer, String> verdicts(long candidateId) {
        Map<Integer, String> out = new LinkedHashMap<>();
        for (RoundFeedback f : feedback.findByCandidate(candidateId)) {
            if (f.verdict() != null) {
                out.putIfAbsent(f.forStage().roundNumber(), f.verdict().name());
            }
        }
        return out;
    }

    /** Every word the manager gave appears in the name, as a whole word or its start ("priya" finds "Priya Sharma"). */
    private static boolean nameMatches(String candidateName, String wanted) {
        if (wanted == null || wanted.isBlank()) {
            return true;
        }
        List<String> words = List.of(candidateName.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"));
        for (String w : wanted.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (!w.isEmpty() && words.stream().noneMatch(x -> x.startsWith(w))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isFinalistsFilter(String wanted) {
        return wanted != null && wanted.strip().equalsIgnoreCase("finalists");
    }

    private static boolean stageMatches(Stage stage, String wanted) {
        if (wanted == null || wanted.isBlank() || wanted.equalsIgnoreCase("all")) {
            return true;
        }
        String w = wanted.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return stage(stage).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "").equals(w)
                || stage.name().toLowerCase(Locale.ROOT).replace("_", "").equals(w);
    }

    static String stage(Stage stage) {
        return switch (stage) {
            case APPLIED -> "Applied";
            case SCREENED -> "Screened";
            case OFFER -> "Offer";
            case HIRED -> "Hired";
            case REJECTED -> "Rejected";
            default -> stage.roundNumber() == 1 ? "Round 1 (AI interview)" : "Round " + stage.roundNumber();
        };
    }

    private ObjectNode error(String message) {
        return json.createObjectNode().put("error", message);
    }
}
