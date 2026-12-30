package app.suishouyi;

import android.content.Context;
import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Takes lines from the screen to the chatbox, one after another so each has the one before as
 * context. Lives as long as the app does. Everything here runs on the main thread, except what is
 * handed to an executor.
 */
final class Engine {
    interface Watcher {
        void changed();

        /** The user speaks: only {@link Voice#level} or {@link Voice#soFar} changed. */
        default void hearing() {
        }
    }

    interface Tested {
        void done(String result, boolean good);
    }

    private static final long SEARCH_MS = 4000;
    private static final long REST_MS = 5000;
    /** Others answer the same question within moments. */
    private static final long OTHERS_MS = 1000;
    private static final long STALE_MS = 60_000;
    /** How often VRChat is told that the user still speaks. */
    private static final long SPEAKING_MS = 1000;

    private static Engine only;

    static Engine of(Context context) {
        if (only == null) only = new Engine(context.getApplicationContext());
        return only;
    }

    final Store store;
    final Voice voice;
    final List<Line> lines;
    /** PCs with VRChat that answered the last search. */
    final List<Discovery.Found> found = new ArrayList<>();
    /** The same for the search that is running. */
    private final List<Discovery.Found> answers = new ArrayList<>();
    boolean searching;
    /** The last search was in vain. Stays while the next one runs, so texts do not flicker. */
    boolean missed;
    private boolean searchAgain;

    private final Lan lan;
    private final Chatbox chatbox;
    private final Translator translator = new Translator();
    private final ExecutorService translating = Executors.newSingleThreadExecutor();
    private final ExecutorService finding = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable search = this::search;
    private final List<Watcher> watchers = new ArrayList<>();
    private Line working;
    /** The line in the works is ready and waits for the first PC to turn up. */
    private boolean held;
    private long foundAt;
    private long spokeAt;

    private Engine(Context context) {
        store = new Store(context);
        voice = new Voice(context, store, new Voice.Owner() {
            @Override
            public void changed() {
                Engine.this.changed();
            }

            @Override
            public void hearing() {
                Engine.this.hearing();
            }

            @Override
            public void submit(String text) {
                Engine.this.submit(text);
                composing(false);
            }
        });
        lines = store.lines();
        lan = new Lan(context, () -> main.post(this::networkChanged));
        chatbox = new Chatbox(lan);
        aim();
    }

    // The screen

    void watch(Watcher watcher) {
        watchers.add(watcher);
        if (watchers.size() > 1) return;
        // The PC may have moved while nobody was looking
        if (SystemClock.elapsedRealtime() - foundAt > STALE_MS) found.clear();
        searchNow();
    }

    void unwatch(Watcher watcher) {
        watchers.remove(watcher);
    }

    private void changed() {
        for (Watcher watcher : new ArrayList<>(watchers)) watcher.changed();
    }

    private void hearing() {
        long now = SystemClock.elapsedRealtime();
        if (now - spokeAt > SPEAKING_MS) {
            spokeAt = now;
            composing(true);
        }
        for (Watcher watcher : new ArrayList<>(watchers)) watcher.hearing();
    }

    // Lines

    void submit(String text) {
        Line line = new Line(System.currentTimeMillis(), Texts.strip(text), store.source(), store.target());
        lines.add(line);
        store.save(lines);
        next();
        changed();
    }

    /** Has the line translated and sent once more, or only sent when it has its translation. */
    void retry(Line line) {
        line.state = Line.State.WORKING;
        line.problem = "";
        next();
        changed();
    }

    void sendOriginal(Line line) {
        line.target = Languages.ORIGINAL;
        retry(line);
    }

    void clear() {
        working = null;
        held = false;
        lines.clear();
        store.save(lines);
        changed();
    }

    /** Spoken words that go straight out keep the typing dots on while they are recognized. */
    void composing(boolean on) {
        chatbox.composing(on || voice.sending());
    }

    private void next() {
        if (working != null) return;
        for (Line line : lines) {
            if (line.state != Line.State.WORKING) continue;
            working = line;
            boolean asTyped = line.target.isEmpty() || !Texts.hasWords(line.text);
            if (asTyped || !line.translation.isEmpty()) send(line);
            else translate(line);
            return;
        }
    }

    private void translate(Line line) {
        List<Prompt.Earlier> earlier = Memory.before(line, lines, store.memoryLines(), store.memoryMinutes() * 60_000L);
        chatbox.translating(true);
        ask(line.text, line.source, line.target, earlier, (translation, failure) -> {
            if (working != line) return;
            if (failure == null) {
                line.translation = translation;
                send(line);
                return;
            }
            chatbox.translating(false);
            settle(line, Line.State.UNTRANSLATED, explain(failure));
        });
    }

    private String explain(Failure failure) {
        Resources texts = store.texts();
        boolean settings = failure.why == Failure.Why.KEY || failure.why == Failure.Why.SETUP;
        return settings ? texts.getString(R.string.see_settings, failure.text(texts)) : failure.text(texts);
    }

    private void send(Line line) {
        held = pcAddress().isEmpty() && searching;
        if (held) return;
        String text = line.shown();
        if (store.showOriginal() && !line.translation.isEmpty()) text = line.text + " (" + line.translation + ")";
        chatbox.show(text, error -> main.post(() -> {
            if (working != line) return;
            settle(line, error == null ? Line.State.SENT : Line.State.UNSENT, error == null ? "" : unsent());
            if (error != null) searchNow();
        }));
        chatbox.translating(false);
    }

    private void settle(Line line, Line.State state, String problem) {
        line.state = state;
        line.problem = problem;
        working = null;
        store.save(lines);
        next();
        changed();
    }

    private interface Asked {
        void done(String translation, Failure failure);
    }

    private void ask(String text, String source, String target, List<Prompt.Earlier> earlier, Asked asked) {
        Service service;
        try {
            service = store.service();
        } catch (Failure notReady) {
            main.post(() -> asked.done(null, notReady));
            return;
        }
        translating.execute(() -> {
            String translation = null;
            Failure failure = null;
            try {
                translation = translator.translate(service, text, source, target, earlier);
            } catch (Failure failed) {
                failure = failed;
            } catch (InterruptedException | RuntimeException broken) {
                failure = new Failure(Failure.Why.BROKEN, 0, String.valueOf(broken));
            }
            String result = translation;
            Failure why = failure;
            main.post(() -> asked.done(result, why));
        });
    }

    /** Translates a fixed line with the current settings, without sending it anywhere. */
    void test(Tested tested) {
        Resources texts = store.texts();
        // The line is in the language of the app, so that must not be the target as well
        String source = store.language();
        String chosen = store.target();
        String target = chosen.isEmpty() || chosen.equals(source) ? Languages.usual(source).get(0) : chosen;
        long start = SystemClock.elapsedRealtime();
        ask(texts.getString(R.string.test_line), source, target, new ArrayList<>(), (translation, failure) -> {
            float seconds = (SystemClock.elapsedRealtime() - start) / 1000f;
            tested.done(failure == null ? texts.getString(R.string.test_good, seconds, translation)
                    : failure.fullText(texts), failure == null);
        });
    }

    void testChatbox(Tested tested) {
        Resources texts = store.texts();
        chatbox.show(texts.getString(R.string.chatbox_line), error -> main.post(() -> tested.done(
                error == null ? texts.getString(R.string.chatbox_sent, pcAddress()) : unsent(), error == null)));
    }

    private String unsent() {
        return store.texts().getString(!pcAddress().isEmpty() ? R.string.unsent_offline
                : found.isEmpty() ? R.string.unsent_no_pc : R.string.unsent_several);
    }

    // The PC

    /** Where lines go, or an empty text. */
    String pcAddress() {
        return store.address().isEmpty() ? store.get("pc.last", "") : store.address();
    }

    /** Whether VRChat answered from there. */
    boolean pcSeen() {
        for (Discovery.Found one : found) if (one.address.equals(pcAddress())) return true;
        return false;
    }

    void choose(Discovery.Found pc) {
        store.set("pc.last", pc.address);
        store.set("pc.lastPort", pc.port);
        aim();
        release();
        changed();
    }

    private void release() {
        if (held) send(working);
    }

    /** After the address was changed in the settings. */
    void aim() {
        int port = store.port();
        if (port == 0 && store.address().isEmpty()) port = store.number("pc.lastPort", 0);
        lan.aim(pcAddress(), port == 0 ? Store.PORT : port);
    }

    private void networkChanged() {
        found.clear();
        answers.clear();
        searchAgain = searching;
        searchNow();
        changed();
    }

    void searchNow() {
        missed = false;
        searchSoon(0);
    }

    private void searchSoon(long delay) {
        main.removeCallbacks(search);
        main.postDelayed(search, delay);
    }

    private void search() {
        if (searching || watchers.isEmpty() || pcSeen()) return;
        searching = true;
        changed();
        answers.clear();
        finding.execute(() -> {
            try {
                lan.search(SEARCH_MS, one -> main.post(() -> heard(one)));
            } catch (InterruptedException | RuntimeException stopped) {
                // Looked for again below
            }
            main.post(() -> {
                searching = false;
                missed = found.isEmpty();
                chooseOnly();
                release();
                searchSoon(searchAgain ? 0 : REST_MS);
                searchAgain = false;
                changed();
            });
        });
    }

    private void heard(Discovery.Found one) {
        for (Discovery.Found known : answers) {
            if (known.address.equals(one.address) && known.port >= one.port) return;
        }
        if (answers.isEmpty()) found.clear();
        answers.removeIf(known -> known.address.equals(one.address));
        found.removeIf(known -> known.address.equals(one.address));
        answers.add(one);
        found.add(one);
        foundAt = SystemClock.elapsedRealtime();
        if (one.address.equals(store.get("pc.last", ""))) choose(one);
        else main.postDelayed(this::chooseOnly, OTHERS_MS);
        changed();
    }

    /** The first PC ever is taken by itself. Later ones may belong to somebody else. */
    private void chooseOnly() {
        if (found.size() == 1 && pcAddress().isEmpty()) choose(found.get(0));
    }

    /** Whether the user has to say which PC is meant. */
    boolean choiceNeeded() {
        return !found.isEmpty() && !pcSeen() && store.address().isEmpty()
                && (found.size() > 1 || !pcAddress().isEmpty());
    }
}
