package app.suishouyi;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Shows lines in VRChat's chatbox: long ones page by page, a new one instead of what is left. */
final class Chatbox {
    interface Wire {
        void send(byte[] packet) throws IOException;
    }

    interface Sent {
        /** The error is null when the first page went out. */
        void done(IOException error);
    }

    static final int WIDTH = 144;
    private static final long PAGE_MS = 3000;
    private static final long COMPOSING_MS = 3000;
    private static final long TRANSLATING_MS = 10_000;

    private final Wire wire;
    private final ScheduledExecutorService thread = Executors.newSingleThreadScheduledExecutor(run -> {
        Thread osc = new Thread(run, "osc");
        osc.setDaemon(true);
        return osc;
    });
    private final Deque<String> pages = new ArrayDeque<>();
    private Future<?> nextPage;
    private long composingUntil;
    private long translatingUntil;
    private Future<?> typingEnds;
    private boolean typing;

    Chatbox(Wire wire) {
        this.wire = wire;
    }

    void show(String text, Sent sent) {
        thread.execute(() -> {
            if (nextPage != null) nextPage.cancel(false);
            pages.clear();
            pages.addAll(split(text));
            sent.done(sendPage());
        });
    }

    static List<String> split(String text) {
        return Texts.pages(Texts.strip(text), WIDTH);
    }

    /** Shows the typing dots for a moment, or no longer. */
    void composing(boolean on) {
        thread.execute(() -> {
            composingUntil = on ? now() + COMPOSING_MS : 0;
            showTyping();
        });
    }

    void translating(boolean on) {
        thread.execute(() -> {
            translatingUntil = on ? now() + TRANSLATING_MS : 0;
            showTyping();
        });
    }

    private IOException sendPage() {
        IOException error = send(Osc.chatbox(pages.remove()));
        if (!pages.isEmpty()) {
            nextPage = thread.schedule((Runnable) this::sendPage, PAGE_MS, TimeUnit.MILLISECONDS);
        }
        return error;
    }

    private void showTyping() {
        if (typingEnds != null) typingEnds.cancel(false);
        long left = Math.max(composingUntil, translatingUntil) - now();
        if (left > 0) typingEnds = thread.schedule(this::showTyping, left, TimeUnit.MILLISECONDS);
        boolean wanted = left > 0;
        if (typing != wanted && send(Osc.typing(wanted)) == null) typing = wanted;
    }

    private IOException send(byte[] packet) {
        try {
            wire.send(packet);
            return null;
        } catch (IOException error) {
            return error;
        }
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }
}
