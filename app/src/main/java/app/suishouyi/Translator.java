package app.suishouyi;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Translates one line at a time, asking again or elsewhere when a service is slow. */
final class Translator {
    private static final int REQUEST_MS = 20_000;
    private static final int LINE_MS = 30_000;

    private static final class Route {
        int current;
        int moves;
        long until;
    }

    private static final class Result {
        final int step;
        final String text;
        final Failure failure;

        Result(int step, String text, Failure failure) {
            this.step = step;
            this.text = text;
            this.failure = failure;
        }
    }

    private final Map<String, Route> routes = new HashMap<>();
    private final ExecutorService pool = Executors.newCachedThreadPool(run -> {
        Thread thread = new Thread(run, "ask");
        thread.setDaemon(true);
        return thread;
    });

    synchronized String translate(Service service, String text, String source, String target,
            List<Prompt.Earlier> earlier) throws Failure, InterruptedException {
        for (int i = 0; i < service.key.length(); i++) {
            if (service.key.charAt(i) <= ' ' || service.key.charAt(i) > '~') {
                throw new Failure(Failure.Why.SETUP, 0, "密钥里有空格或中文等不能用的字符，请重新粘贴");
            }
        }
        String system = Prompt.system(service.luna(), source, target);
        String user = Prompt.user(text, earlier, target);
        Race.Plan plan = service.plan();
        Route route = routes.computeIfAbsent(service.id(), id -> new Route());
        long now = now();
        if (route.current > 0 && now >= route.until) {
            route.current = 0;
            route.moves = 0;
        }
        Race.Step[] steps = plan.routes[route.current];
        Race race = new Race(steps, now);
        long deadline = now + LINE_MS;
        BlockingQueue<Result> results = new LinkedBlockingQueue<>();
        List<Http> running = new ArrayList<>();
        Failure told = null;
        try {
            while (true) {
                for (int step : race.advance(now)) {
                    Service.Outgoing out = service.request(steps[step].endpoint, system, user, text);
                    Http http = new Http();
                    running.add(http);
                    int millis = (int) Math.max(1, Math.min(REQUEST_MS, deadline - now));
                    pool.execute(() -> {
                        try {
                            results.add(new Result(step, http.ask(service.kind, out, millis), null));
                        } catch (Failure failure) {
                            results.add(new Result(step, null, failure));
                        } catch (RuntimeException broken) {
                            results.add(new Result(step, null,
                                    new Failure(Failure.Why.NETWORK, 0, String.valueOf(broken))));
                        }
                    });
                }
                if (race.lost()) {
                    route.current = 0;
                    route.moves = 0;
                    throw told;
                }
                now = now();
                Result result = results.poll(Math.min(race.nextWake(), deadline) - now, TimeUnit.MILLISECONDS);
                now = now();
                if (result == null) {
                    if (now >= deadline) throw new Failure(Failure.Why.TIMEOUT);
                } else if (result.failure == null) {
                    settle(plan, route, steps[result.step].movesTo, now);
                    return result.text;
                } else {
                    // A refusal says more than a request that merely got no answer
                    if (told == null || told.retryable()) told = result.failure;
                    race.failed(result.step, result.failure.retryable());
                }
            }
        } finally {
            for (Http http : running) pool.execute(http::cancel);
        }
    }

    private static void settle(Race.Plan plan, Route route, int movedTo, long now) {
        if (movedTo == 0) {
            if (route.current == 0) route.moves = 0;
        } else if (++route.moves >= plan.movesToStay) {
            route.current = movedTo;
            route.until = now + plan.stays;
        }
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }
}
