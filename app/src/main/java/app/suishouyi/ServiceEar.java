package app.suishouyi;

import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Records until the user is done and has a service write it down. */
final class ServiceEar implements Voice.Ear, Recording.Heard {
    static final int ANSWER_MS = 30_000;
    /** The button was only brushed. */
    private static final int SHORTEST = Recording.SECOND / 2;

    private static final ExecutorService ASKING = Executors.newCachedThreadPool(run -> {
        Thread thread = new Thread(run, "speech");
        thread.setDaemon(true);
        return thread;
    });

    private final Resources texts;
    private final Speech speech;
    private final String source;
    private final Voice.Said said;
    private final Recording recording = new Recording(this);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable late = () -> {
        stopAsking();
        answered(null, new Failure(Failure.Why.TIMEOUT));
    };
    private byte[] sound;
    private boolean cancelled;
    private Http asked;

    ServiceEar(Resources texts, Speech speech, String source, Voice.Said said) {
        this.texts = texts;
        this.speech = speech;
        this.source = source;
        this.said = said;
    }

    @Override
    public void start() {
        recording.start();
    }

    @Override
    public void finish() {
        if (sound == null) recording.stop();
        else ask();
    }

    @Override
    public void cancel() {
        cancelled = true;
        recording.drop();
        stopAsking();
    }

    private void stopAsking() {
        main.removeCallbacks(late);
        Http open = asked;
        asked = null;
        if (open != null) ASKING.execute(open::cancel);
    }

    @Override
    public void level(int level) {
        main.post(() -> said.level(level));
    }

    @Override
    public void failed() {
        main.post(() -> said.failed(texts.getString(R.string.microphone_broken), Voice.Remedy.NONE));
    }

    @Override
    public void ended(byte[] sound, boolean audible) {
        main.post(() -> {
            if (cancelled) return;
            this.sound = sound;
            said.recognizing();
            if (sound.length < SHORTEST) said.done("");
            else if (audible) ask();
            else said.failed(texts.getString(R.string.microphone_silent), Voice.Remedy.NONE);
        });
    }

    private void ask() {
        Http http = new Http();
        asked = http;
        main.postDelayed(late, ANSWER_MS);
        ASKING.execute(() -> {
            String text = null;
            Failure failure = null;
            try {
                text = http.ask(speech.request(Recording.wav(sound), source), ANSWER_MS, speech::read);
            } catch (Failure failed) {
                failure = failed;
            } catch (RuntimeException broken) {
                failure = new Failure(Failure.Why.REFUSED, 0, String.valueOf(broken));
            }
            String result = text;
            Failure why = failure;
            main.post(() -> {
                if (asked != http) return;
                asked = null;
                main.removeCallbacks(late);
                answered(result, why);
            });
        });
    }

    private void answered(String text, Failure failure) {
        if (failure == null) said.done(text);
        else said.failed(explain(failure, texts), remedy(failure.why));
    }

    private static Voice.Remedy remedy(Failure.Why why) {
        switch (why) {
            case KEY: case DENIED: case BALANCE: case MISSING: case REFUSED: case SETUP:
                return Voice.Remedy.SETTINGS;
            case LONG:
                return Voice.Remedy.NONE;
            default:
                return Voice.Remedy.AGAIN;
        }
    }

    /** What is wrong, and what a tap does about it. */
    static String explain(Failure failure, Resources texts) {
        Voice.Remedy remedy = remedy(failure.why);
        String text = texts.getString(remedy == Voice.Remedy.AGAIN ? R.string.voice_retry
                : remedy == Voice.Remedy.SETTINGS ? R.string.voice_settings : R.string.voice_problem, failure.text(texts));
        // The settings have no test for this, so the service's own words have to show up here
        boolean unclear = failure.why == Failure.Why.REFUSED || failure.why == Failure.Why.MISSING;
        return unclear && !failure.detail.isEmpty() ? text + "\n" + failure.detail : text;
    }
}
