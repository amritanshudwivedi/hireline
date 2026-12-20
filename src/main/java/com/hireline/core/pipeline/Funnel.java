package com.hireline.core.pipeline;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.hireline.core.candidate.Stage;

/**
 * The pipeline gap math (CLAUDE.md, Decision rules). Pure: counts and rates in, forecast out.
 * <ul>
 *   <li>A step's pass rate is measured (passed / decided) once it has enough decisions, else assumed.</li>
 *   <li>A stage's pass rate to hire is the product of the rates of every step from it to HIRED.</li>
 *   <li>Expected hires = hired + the sum over open stages of (people there × their rate to hire).</li>
 *   <li>Needed at a stage = hires still short / that stage's rate to hire. None when a step after it has a 0%
 *       rate: adding people cannot close the gap until someone passes that step.</li>
 * </ul>
 * The steps follow the goal's current round plan. A candidate pinned to a plan with another number of rounds is
 * read through it: their last round is its last round, and their earlier rounds map to the same round number,
 * capped below the last. A step counts as passed by any move forward from its first stage, so a skipped
 * (collapsed) round never hides a pass.
 */
public final class Funnel {

    private Funnel() {
    }

    /**
     * One candidate: where they are now, every move they made (from stage_event; entries have from = null),
     * and the number of rounds in their own round plan (0 if not pinned yet: the current plan applies).
     */
    public record Path(Stage current, List<Move> moves, int rounds) {
        public Path {
            moves = List.copyOf(moves);
        }

        public Path(Stage current, List<Move> moves) {
            this(current, moves, 0);
        }
    }

    public record Move(Stage from, Stage to) {
    }

    /**
     * @param passed people who moved from → to
     * @param failed people now rejected from this step's first stage
     * @param measured true if passed + failed reached the minimum, so the rate comes from them
     */
    public record Step(Stage from, Stage to, StepKind kind, int passed, int failed, boolean measured, double rate) {
        public int decided() {
            return passed + failed;
        }
    }

    public record Row(Stage stage, int count, double rateToHire, double expectedHires) {
    }

    /**
     * @param shortBy hires missing from the forecast (0 when on track), rounded up
     * @param neededAt for each open stage, how many more people there would close the gap (0 when on track;
     *                 missing when a later step's rate is 0, see {@link #blockedAt()})
     */
    public record Forecast(int target, int hired, double expectedHires, int shortBy, List<Step> steps, List<Row> rows,
                           Map<Stage, Integer> neededAt, Map<Stage, Integer> reachedAt) {

        public boolean isShort() {
            return shortBy > 0;
        }

        /** The first step with a 0% rate, if any: nobody gets past it, so no number of people closes a gap. */
        public java.util.Optional<Step> blockedAt() {
            return steps.stream().filter(s -> s.rate() == 0).findFirst();
        }

        public Row row(Stage stage) {
            return rows.stream().filter(r -> r.stage() == stage).findFirst().orElseThrow();
        }

        /**
         * How many people got at least as far as this stage, for the dashboard's funnel chart: each person counts at
         * every stage up to the furthest one they reached (where they are, where they were rejected from, or the
         * furthest move), so the funnel never widens further down, also for someone on a plan with fewer rounds
         * whose last round reads as the current last one.
         */
        public int reached(Stage stage) {
            return reachedAt.getOrDefault(stage, 0);
        }
    }

    /** The steps of a plan with this many rounds, in order. */
    private static List<Stage[]> stepStages(int rounds) {
        List<Stage> order = order(rounds);
        List<Stage[]> steps = new ArrayList<>();
        for (int i = 0; i + 1 < order.size(); i++) {
            steps.add(new Stage[] {order.get(i), order.get(i + 1)});
        }
        return steps;
    }

    /** APPLIED, SCREENED, ROUND_1 … ROUND_n, OFFER, HIRED. */
    public static List<Stage> order(int rounds) {
        List<Stage> order = new ArrayList<>(List.of(Stage.APPLIED, Stage.SCREENED));
        for (int r = 1; r <= rounds; r++) {
            order.add(Stage.round(r));
        }
        order.add(Stage.OFFER);
        order.add(Stage.HIRED);
        return order;
    }

    static StepKind kind(Stage from) {
        return switch (from) {
            case APPLIED -> StepKind.SCREENING;
            case SCREENED -> StepKind.INVITE;
            case ROUND_1 -> StepKind.AI_INTERVIEW;
            case OFFER -> StepKind.OFFER;
            default -> StepKind.HUMAN_ROUND;
        };
    }

    public static Forecast forecast(int target, int rounds, List<Path> paths, Map<StepKind, Double> assumed,
                                    int minDecisions) {
        List<Stage> order = order(rounds);
        List<Path> read = paths.stream().map(p -> onPlan(p, rounds)).toList();
        List<Step> steps = new ArrayList<>();
        for (Stage[] pair : stepStages(rounds)) {
            Stage from = pair[0];
            Stage to = pair[1];
            int passed = (int) read.stream()
                    .filter(p -> p.moves().stream().anyMatch(m -> m.from() == from && isForward(order, m)))
                    .count();
            int failed = (int) read.stream()
                    .filter(p -> p.current() == Stage.REJECTED && rejectedFrom(p) == from)
                    .count();
            boolean measured = passed + failed >= minDecisions && passed + failed > 0;
            double rate = measured ? (double) passed / (passed + failed) : assumed.get(kind(from));
            steps.add(new Step(from, to, kind(from), passed, failed, measured, rate));
        }

        Map<Stage, Double> rateToHire = new EnumMap<>(Stage.class);
        double rate = 1.0;
        rateToHire.put(Stage.HIRED, rate);
        for (int i = steps.size() - 1; i >= 0; i--) {
            rate *= steps.get(i).rate();
            rateToHire.put(steps.get(i).from(), rate);
        }

        int hired = (int) read.stream().filter(p -> p.current() == Stage.HIRED).count();
        List<Row> rows = new ArrayList<>();
        double expected = hired;
        for (Stage stage : order.subList(0, order.size() - 1)) {
            int count = (int) read.stream().filter(p -> p.current() == stage).count();
            double share = count * rateToHire.get(stage);
            rows.add(new Row(stage, count, rateToHire.get(stage), share));
            expected += share;
        }
        double missing = target - expected;
        int shortBy = missing > 1e-9 ? (int) Math.ceil(missing - 1e-9) : 0;
        Map<Stage, Integer> neededAt = new EnumMap<>(Stage.class);
        for (Row row : rows) {
            if (shortBy == 0) {
                neededAt.put(row.stage(), 0);
            } else if (row.rateToHire() > 0) {
                neededAt.put(row.stage(), (int) Math.ceil(missing / row.rateToHire() - 1e-9));
            }
        }
        Map<Stage, Integer> reachedAt = new EnumMap<>(Stage.class);
        for (Path path : read) {
            int furthest = order.indexOf(path.current());
            for (Move move : path.moves()) {
                furthest = Math.max(furthest, Math.max(order.indexOf(move.from()), order.indexOf(move.to())));
            }
            for (int i = 0; i <= furthest; i++) {
                reachedAt.merge(order.get(i), 1, Integer::sum);
            }
        }
        return new Forecast(target, hired, expected, shortBy, steps, rows, neededAt, reachedAt);
    }

    /** The candidate's stages read through the current plan; moves that collapse to "stay" are dropped. */
    static Path onPlan(Path path, int rounds) {
        int own = path.rounds() > 0 ? path.rounds() : rounds;
        List<Move> moves = path.moves().stream()
                .map(m -> new Move(map(m.from(), own, rounds), map(m.to(), own, rounds)))
                .filter(m -> m.from() != m.to())
                .toList();
        return new Path(map(path.current(), own, rounds), moves, rounds);
    }

    /** Round r of a plan with {@code own} rounds, on a plan with {@code rounds}: last stays last, others capped. */
    public static Stage map(Stage stage, int own, int rounds) {
        if (stage == null || !stage.isRound()) {
            return stage;
        }
        int r = stage.roundNumber();
        if (own == rounds && r <= rounds) {
            return stage;
        }
        return r >= own ? Stage.round(rounds) : Stage.round(Math.min(r, rounds - 1));
    }

    private static boolean isForward(List<Stage> order, Move move) {
        int to = order.indexOf(move.to());
        return to > order.indexOf(move.from()) && order.indexOf(move.from()) >= 0;
    }

    /** The stage of the candidate's latest move into REJECTED. */
    private static Stage rejectedFrom(Path path) {
        Stage from = null;
        for (Move move : path.moves()) {
            if (move.to() == Stage.REJECTED) {
                from = move.from();
            }
        }
        return from;
    }
}
