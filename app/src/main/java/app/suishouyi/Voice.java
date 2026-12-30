package app.suishouyi;

import android.content.Context;

/** Speaking instead of typing. Everything here runs on the main thread. */
final class Voice {
    enum State {
        IDLE,
        LISTENING,
        /** The user is done, the words are not there yet. */
        RECOGNIZING
    }

    /** What helps when there are no words. */
    enum Remedy { NONE, AGAIN, SETTINGS, PERMISSION }

    /** Where words come from. */
    interface Ear {
        void start();

        /** The user is done speaking, or wants the same recording recognized once more. */
        void finish();

        void cancel();
    }

    /** What an ear tells. Nothing comes after {@link #done} or {@link #failed}. */
    interface Said {
        void level(int level);

        void soFar(String text);

        /** The ear stopped listening by itself. */
        void recognizing();

        void done(String text);

        void failed(String problem, Remedy remedy);
    }

    interface Owner {
        void changed();

        /** Only {@link #level} or {@link #soFar} did. */
        void hearing();

        void submit(String text);
    }

    static final int LOUDEST = 10_000;

    State state = State.IDLE;
    int level;
    /** What the phone has understood while the user still speaks. Services only answer at the end. */
    String soFar = "";
    String problem = "";
    Remedy remedy = Remedy.NONE;

    private final Context context;
    private final Store store;
    private final Owner owner;
    private Round round;
    /** Has a recording that no service has recognized yet. */
    private Round unheard;
    /** What was typed around the words that are sent as soon as they are there. */
    private String[] around;
    private String words;

    Voice(Context context, Store store, Owner owner) {
        this.context = context;
        this.store = store;
        this.owner = owner;
    }

    boolean busy() {
        return state != State.IDLE;
    }

    /** Whether the words go straight out. */
    boolean sending() {
        return around != null;
    }

    void start() {
        if (busy()) return;
        forget();
        Round started = new Round();
        if (store.speechKind() == Speech.Kind.PHONE) {
            started.ear = new PhoneEar(context, store.texts(), store.source(), started);
        } else {
            try {
                started.ear = new ServiceEar(store.texts(), store.speech(), store.source(), started);
            } catch (Failure notReady) {
                fail(ServiceEar.explain(notReady, store.texts()), Remedy.SETTINGS);
                return;
            }
        }
        begin(started, State.LISTENING);
        started.ear.start();
    }

    /** The recording from before, once the reason it failed may be gone. */
    void again() {
        if (busy() || unheard == null) return;
        Round before = unheard;
        forget();
        begin(before, State.RECOGNIZING);
        before.ear.finish();
    }

    private void begin(Round next, State state) {
        round = next;
        this.state = state;
        level = 0;
        soFar = "";
        owner.changed();
    }

    /** The user is done speaking. The words go to the text field. */
    void finish() {
        if (state != State.LISTENING) return;
        state = State.RECOGNIZING;
        owner.changed();
        round.ear.finish();
    }

    /** The words are to be sent at once, between what was typed already. */
    void send(String before, String after) {
        if (!busy()) return;
        around = new String[]{before, after};
        if (state == State.LISTENING) finish();
        else owner.changed();
    }

    void cancel() {
        if (!busy()) return;
        Ear ear = round.ear;
        end();
        giveBack();
        ear.cancel();
        owner.changed();
    }

    void refused() {
        fail(store.texts().getString(R.string.microphone_forbidden), Remedy.PERMISSION);
    }

    /** Drops what went wrong, and the recording that was kept for another try. */
    void forget() {
        unheard = null;
        remedy = Remedy.NONE;
        if (problem.isEmpty()) return;
        problem = "";
        owner.changed();
    }

    /** Words for the text field, once, or null. */
    String take() {
        String taken = words;
        words = null;
        return taken;
    }

    private void end() {
        round = null;
        state = State.IDLE;
        level = 0;
        soFar = "";
    }

    /** Typed text is not lost only because the spoken part is. */
    private void giveBack() {
        if (around == null) return;
        String typed = around[0] + around[1];
        if (!typed.isEmpty()) words = typed;
        around = null;
    }

    private void fail(String problem, Remedy remedy) {
        giveBack();
        this.problem = problem;
        this.remedy = remedy;
        owner.changed();
    }

    private final class Round implements Said {
        Ear ear;

        @Override
        public void level(int level) {
            if (round != this || state != State.LISTENING) return;
            // Falls slower than it rises, which is easier to look at
            Voice.this.level = Math.max(level, Voice.this.level * 3 / 4);
            owner.hearing();
        }

        @Override
        public void soFar(String text) {
            if (round != this) return;
            soFar = text;
            owner.hearing();
        }

        @Override
        public void recognizing() {
            if (round != this || state != State.LISTENING) return;
            state = State.RECOGNIZING;
            owner.changed();
        }

        @Override
        public void done(String text) {
            if (round != this) return;
            end();
            if (text.isEmpty()) {
                fail(store.texts().getString(R.string.not_understood), Remedy.NONE);
                return;
            }
            if (around == null) {
                words = text;
            } else {
                String whole = around[0] + Texts.between(around[0], text, around[1]) + around[1];
                around = null;
                owner.submit(whole);
            }
            owner.changed();
        }

        @Override
        public void failed(String problem, Remedy remedy) {
            if (round != this) return;
            end();
            if (remedy == Remedy.AGAIN) unheard = this;
            fail(problem, remedy);
        }
    }
}
