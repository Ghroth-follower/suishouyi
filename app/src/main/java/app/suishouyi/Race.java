package app.suishouyi;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Decides when a line is asked again, or elsewhere, while no answer is in. The first usable
 * answer wins. The steps and times are PuriPuly's.
 */
final class Race {
    static final class Step {
        final int endpoint;
        /** Milliseconds from the start, or from the start of {@link #afterStep}. */
        final long after;
        int afterStep = -1;
        boolean onFirstError;
        int[] onErrorOf = {};
        /** The route later lines take once this step was needed, 0 for none. */
        int movesTo;

        private Step(int endpoint, long after) {
            this.endpoint = endpoint;
            this.after = after;
        }
    }

    static final class Plan {
        final Step[][] routes;
        /** How many lines in a row have to move before later ones start on the other route. */
        final int movesToStay;
        final long stays;

        Plan(int movesToStay, long stays, Step[]... routes) {
            this.routes = routes;
            this.movesToStay = movesToStay;
            this.stays = stays;
        }
    }

    private static final long AGAIN = 1300;
    private static final long HOUR = 3_600_000;

    static final Plan SINGLE = new Plan(1, 0, new Step[]{at(0, 0)});
    static final Plan HEDGED = new Plan(1, 0, new Step[]{at(0, 0), again(0)});
    static final Plan LAST_RESORT = new Plan(1, 0, new Step[]{at(0, 0), again(0), at(1, 4400)});
    static final Plan TWO_ROUTES = new Plan(1, HOUR,
            new Step[]{at(0, 0), again(1), elsewhere(2, 4000, 1, 0, 1)},
            new Step[]{at(2, 0), again(2)});
    static final Plan THREE_ROUTES = new Plan(1, HOUR,
            new Step[]{at(0, 0), again(0), elsewhere(1, 4000, 1, 0, 1), afterStep(2, elsewhere(2, AGAIN, 2, 2))},
            new Step[]{at(1, 0), again(1), elsewhere(2, 4000, 2, 0, 1)},
            new Step[]{at(2, 0), again(2)});
    /** PuriPuly asks the small model after 2 s. Typed lines wait longer for the better one. */
    static final Plan LARGE_THEN_SMALL = new Plan(2, 600_000,
            new Step[]{at(0, 0), at(0, AGAIN), elsewhere(1, 4000, 1, 0, 1)},
            new Step[]{at(1, 0), at(1, AGAIN), onFirstError(at(0, 2000))});

    private static Step at(int endpoint, long after) {
        return new Step(endpoint, after);
    }

    private static Step onFirstError(Step step) {
        step.onFirstError = true;
        return step;
    }

    private static Step again(int endpoint) {
        return onFirstError(at(endpoint, AGAIN));
    }

    private static Step elsewhere(int endpoint, long after, int route, int... onErrorOf) {
        Step step = at(endpoint, after);
        step.movesTo = route;
        step.onErrorOf = onErrorOf;
        return step;
    }

    private static Step afterStep(int index, Step step) {
        step.afterStep = index;
        return step;
    }

    private enum Progress { WAITING, RUNNING, FAILED, REFUSED, DROPPED }

    private final Step[] steps;
    private final long started;
    private final Progress[] progress;
    private final long[] since;
    private boolean refused;

    Race(Step[] steps, long now) {
        this.steps = steps;
        started = now;
        progress = new Progress[steps.length];
        Arrays.fill(progress, Progress.WAITING);
        since = new long[steps.length];
    }

    /** The steps to start now. */
    List<Integer> advance(long now) {
        List<Integer> starts = new ArrayList<>();
        for (int i = 0; i < steps.length; i++) {
            if (progress[i] != Progress.WAITING) continue;
            if (refused && steps[i].movesTo > 0) {
                // Another route cannot help with a refused request
                progress[i] = Progress.DROPPED;
            } else if (now >= due(i) || steps[i].onFirstError && hasFailed(0) || errorOf(steps[i].onErrorOf)) {
                progress[i] = Progress.RUNNING;
                since[i] = now;
                starts.add(i);
            }
        }
        return starts;
    }

    void failed(int step, boolean retryable) {
        progress[step] = retryable ? Progress.FAILED : Progress.REFUSED;
        refused |= !retryable;
    }

    /** When the next step is due, or Long.MAX_VALUE. */
    long nextWake() {
        long next = Long.MAX_VALUE;
        for (int i = 0; i < steps.length; i++) {
            if (progress[i] == Progress.WAITING) next = Math.min(next, due(i));
        }
        return next;
    }

    /** True once nothing runs and nothing is left to start. */
    boolean lost() {
        for (Progress one : progress) {
            if (one == Progress.WAITING || one == Progress.RUNNING) return false;
        }
        return true;
    }

    private long due(int index) {
        int after = steps[index].afterStep;
        if (after < 0) return started + steps[index].after;
        return progress[after] == Progress.RUNNING ? since[after] + steps[index].after : Long.MAX_VALUE;
    }

    private boolean hasFailed(int index) {
        return progress[index] == Progress.FAILED || progress[index] == Progress.REFUSED;
    }

    private boolean errorOf(int[] indexes) {
        for (int index : indexes) if (progress[index] == Progress.FAILED) return true;
        return false;
    }
}
