package app.suishouyi;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.Resources;
import android.icu.util.ULocale;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.List;

/** The recognition that came with the phone. Many phones keep theirs from other apps. */
final class PhoneEar implements Voice.Ear, RecognitionListener {
    private static final long READY_MS = 5000;
    private static final long ANSWER_MS = 10_000;

    private final Context context;
    private final Resources texts;
    private final String source;
    private final Voice.Said said;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable silent = () -> give(R.string.ear_silent);
    /** Nothing goes through here, see {@link #introduce}. */
    private final ServiceConnection introduction = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
        }
    };
    private SpeechRecognizer recognizer;
    private String soFar = "";

    PhoneEar(Context context, Resources texts, String source, Voice.Said said) {
        this.context = context;
        this.texts = texts;
        this.source = source;
        this.said = said;
    }

    static boolean exists(Context context) {
        try {
            return SpeechRecognizer.isRecognitionAvailable(context);
        } catch (RuntimeException broken) {
            return false;
        }
    }

    @Override
    public void start() {
        if (!exists(context)) {
            said.failed(texts.getString(R.string.phone_ear_missing), Voice.Remedy.SETTINGS);
            return;
        }
        main.postDelayed(silent, READY_MS);
        introduce();
        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(context);
            recognizer.setRecognitionListener(this);
            recognizer.startListening(wishes());
        } catch (RuntimeException refused) {
            give(refused.getClass().getSimpleName());
        }
    }

    /**
     * Since Android 12 the system stands between an app and the recognition, which then may not even
     * see the app it works for. To the system that looks like an app without the permission to record.
     * An app that connects directly is seen.
     */
    private void introduce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        try {
            String chosen = Settings.Secure.getString(context.getContentResolver(), "voice_recognition_service");
            ComponentName name = chosen == null ? null : ComponentName.unflattenFromString(chosen);
            if (name == null) return;
            context.bindService(new Intent(RecognitionService.SERVICE_INTERFACE).setComponent(name), introduction,
                    Context.BIND_AUTO_CREATE);
        } catch (RuntimeException refused) {
            // Then it has to work without
        }
    }

    private Intent wishes() {
        Intent wishes = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.getPackageName())
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        if (!source.equals(Languages.AUTO)) {
            wishes.putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale(source));
            wishes.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, locale(source));
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            wishes.putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY);
            wishes.putExtra(RecognizerIntent.EXTRA_MASK_OFFENSIVE_WORDS, false);
        }
        return wishes;
    }

    /** With the country most speakers live in, because not every phone knows a bare language. */
    static String locale(String code) {
        ULocale likely = ULocale.addLikelySubtags(ULocale.forLanguageTag(code));
        return likely.getLanguage() + "-" + likely.getCountry();
    }

    @Override
    public void finish() {
        await(ANSWER_MS);
        try {
            recognizer.stopListening();
        } catch (RuntimeException gone) {
            give(gone.getClass().getSimpleName());
        }
    }

    @Override
    public void cancel() {
        main.removeCallbacks(silent);
        try {
            if (recognizer != null) recognizer.destroy();
        } catch (RuntimeException gone) {
            // Nothing left to stop
        }
        recognizer = null;
        try {
            context.unbindService(introduction);
        } catch (IllegalArgumentException never) {
            // Was not connected
        }
    }

    private void await(long millis) {
        main.removeCallbacks(silent);
        main.postDelayed(silent, millis);
    }

    private void done(String text) {
        cancel();
        said.done(text);
    }

    /** Ends with what there is, or with the reason why there is nothing. */
    private void give(String reason) {
        if (!soFar.isEmpty()) {
            done(soFar);
            return;
        }
        cancel();
        said.failed(texts.getString(R.string.phone_ear_failed, reason), Voice.Remedy.SETTINGS);
    }

    private void give(int reason, Object... about) {
        give(texts.getString(reason, about));
    }

    private static String best(Bundle results) {
        List<String> texts = results == null ? null : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return texts == null || texts.isEmpty() || texts.get(0) == null ? "" : Texts.strip(texts.get(0));
    }

    @Override
    public void onReadyForSpeech(Bundle params) {
        main.removeCallbacks(silent);
    }

    @Override
    public void onBeginningOfSpeech() {
        main.removeCallbacks(silent);
    }

    @Override
    public void onRmsChanged(float decibels) {
        // About -2 for silence and 10 for a loud voice
        said.level((int) (Voice.LOUDEST * Math.max(0, Math.min(1, (decibels + 2) / 12))));
    }

    @Override
    public void onBufferReceived(byte[] buffer) {
    }

    @Override
    public void onEndOfSpeech() {
        await(ANSWER_MS);
        said.recognizing();
    }

    @Override
    public void onPartialResults(Bundle partial) {
        String text = best(partial);
        if (text.isEmpty()) return;
        soFar = text;
        said.soFar(text);
    }

    @Override
    public void onResults(Bundle results) {
        String text = best(results);
        done(text.isEmpty() ? soFar : text);
    }

    @Override
    public void onError(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                done(soFar);
                break;
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                give(R.string.ear_offline);
                break;
            case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED:
            case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE:
                give(R.string.ear_language, Languages.shown(source, texts));
                break;
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                give(R.string.ear_forbidden);
                break;
            default:
                give(R.string.ear_error, error);
        }
    }

    @Override
    public void onEvent(int type, Bundle params) {
    }
}
