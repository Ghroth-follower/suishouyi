package app.suishouyi;

import android.content.res.Resources;

/** Why a service gave no answer. */
final class Failure extends Exception {
    enum Why {
        KEY(R.string.fail_key),
        DENIED(R.string.fail_denied),
        BALANCE(R.string.fail_balance),
        LIMIT(R.string.fail_limit),
        MISSING(R.string.fail_missing),
        REFUSED(R.string.fail_refused),
        LONG(R.string.fail_long),
        SERVER(R.string.fail_server),
        TIMEOUT(R.string.fail_timeout),
        NETWORK(R.string.fail_network),
        ANSWER(R.string.fail_answer),
        /** A mistake in this app. Its text includes the detail. */
        BROKEN(R.string.fail_broken),
        /** Not asked, because a setting is missing or wrong. Each has a text of its own. */
        SETUP(0);

        final int text;

        Why(int text) {
            this.text = text;
        }
    }

    final Why why;
    final int status;
    /** What the service said about it. May be empty. */
    final String detail;
    private final int text;

    private Failure(Why why, int text, int status, String detail) {
        super(why + " " + status + " " + detail);
        this.why = why;
        this.text = text;
        this.status = status;
        this.detail = detail;
    }

    Failure(Why why, int status, String detail) {
        this(why, why.text, status, detail);
    }

    Failure(Why why) {
        this(why, 0, "");
    }

    static Failure setup(int text) {
        return new Failure(Why.SETUP, text, 0, "");
    }

    /** Whether asking elsewhere may help. A wrong key stays wrong. */
    boolean retryable() {
        return status == 0 ? why != Why.SETUP
                : status == 408 || status == 425 || status == 429 || status >= 500 && status < 600;
    }

    /** In words for the person waiting for the answer. */
    String text(Resources texts) {
        return texts.getString(text, detail);
    }

    /** With everything known, for the settings. */
    String fullText(Resources texts) {
        String all = status == 0 ? text(texts) : texts.getString(R.string.with_status, text(texts), status);
        return why == Why.BROKEN || detail.isEmpty() ? all : all + "\n" + detail;
    }
}
