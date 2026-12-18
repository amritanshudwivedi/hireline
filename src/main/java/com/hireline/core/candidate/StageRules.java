package com.hireline.core.candidate;

import java.util.ArrayList;
import java.util.List;

import com.hireline.core.interview.Decision;
import com.hireline.core.profile.RoundOwner;
import com.hireline.core.profile.RoundPlan;

/**
 * Which stage moves are allowed and what each one needs (design rules 3 and 4).
 * <ul>
 *   <li>Forward one step at a time: APPLIED → SCREENED → ROUND_1 … ROUND_n → OFFER → HIRED,
 *       where n is the size of the candidate's round plan.</li>
 *   <li>Any stage except HIRED → REJECTED. HIRED is final.</li>
 *   <li>REJECTED → back to the stage the candidate was rejected from (undo), with a reason.</li>
 * </ul>
 * A reason is required for every reject, every undo, and every override: a move against the AI interview's
 * recommendation (advancing a REJECT, rejecting an ADVANCE). BORDERLINE is the recruiter's call, never an override.
 * A move into a human round needs one interviewer; any other move must not name one.
 */
public final class StageRules {

    private StageRules() {
    }

    /**
     * What is known about the candidate when moving them.
     *
     * @param plan           their round plan (pinned, or the one they would be pinned to); null if none applies yet
     * @param rejectedFrom   for a rejected candidate, the stage they were rejected from
     * @param recommendation the AI interview's recommendation; only counts for moves out of ROUND_1
     */
    public record Context(Stage stage, RoundPlan plan, Stage rejectedFrom, Decision recommendation) {
    }

    /** The result of checking one move. */
    public record Check(List<String> problems, boolean override) {

        public boolean ok() {
            return problems.isEmpty();
        }
    }

    /** Every move allowed from here, forward move first. */
    public static List<Stage> allowedMoves(Context ctx) {
        List<Stage> moves = new ArrayList<>();
        switch (ctx.stage()) {
            case HIRED -> { }
            case REJECTED -> {
                if (ctx.rejectedFrom() != null) {
                    moves.add(ctx.rejectedFrom());
                }
            }
            default -> {
                Stage next = next(ctx.stage(), ctx.plan());
                if (next != null) {
                    moves.add(next);
                }
                moves.add(Stage.REJECTED);
            }
        }
        return moves;
    }

    public static Check check(Context ctx, Stage to, String reason, boolean interviewerChosen) {
        List<String> problems = new ArrayList<>();
        if (!allowedMoves(ctx).contains(to)) {
            problems.add("A candidate in " + ctx.stage() + " cannot move to " + to + ".");
            return new Check(problems, false);
        }
        boolean override = isOverride(ctx, to);
        if (needsReason(ctx, to, override) && (reason == null || reason.isBlank())) {
            problems.add(override
                    ? "This goes against the AI interview's recommendation (" + ctx.recommendation() + "). Give a reason."
                    : to == Stage.REJECTED ? "Give a reason for the rejection." : "Give a reason for undoing the rejection.");
        }
        boolean humanRound = isHumanRound(ctx.plan(), to);
        if (humanRound && !interviewerChosen) {
            problems.add("Choose the interviewer for " + to + ".");
        }
        if (!humanRound && interviewerChosen) {
            problems.add("Only a move into a human round takes an interviewer.");
        }
        return new Check(problems, override);
    }

    public static boolean isOverride(Context ctx, Stage to) {
        if (ctx.stage() != Stage.ROUND_1 || ctx.recommendation() == null) {
            return false;
        }
        return (ctx.recommendation() == Decision.REJECT && to != Stage.REJECTED)
                || (ctx.recommendation() == Decision.ADVANCE && to == Stage.REJECTED);
    }

    public static boolean needsReason(Context ctx, Stage to, boolean override) {
        return override || to == Stage.REJECTED || ctx.stage() == Stage.REJECTED;
    }

    /** A move into ROUND_n where the plan says a person runs round n. */
    public static boolean isHumanRound(RoundPlan plan, Stage to) {
        return to.isRound() && plan != null && to.roundNumber() <= plan.size()
                && plan.round(to.roundNumber()).owner() == RoundOwner.HUMAN;
    }

    private static Stage next(Stage stage, RoundPlan plan) {
        return switch (stage) {
            case APPLIED -> Stage.SCREENED;
            case SCREENED -> plan == null ? null : Stage.ROUND_1;
            case OFFER -> Stage.HIRED;
            default -> {
                if (!stage.isRound() || plan == null) {
                    yield null;
                }
                yield stage.roundNumber() < plan.size() ? Stage.round(stage.roundNumber() + 1) : Stage.OFFER;
            }
        };
    }
}
