package app.suishouyi;

import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Which models there are to choose from, so that nobody has to look up how they are spelled. */
final class Models {
    interface Listed {
        /** Either names, or the reason why there are none. */
        void done(List<String> names, Failure failure);
    }

    private static final int ANSWER_MS = 15_000;
    /** Going by their names these work with sound, pictures or search. */
    private static final Pattern NO_TRANSLATORS = Pattern.compile("(?i)embed|bge|bce-|rerank|whisper|tts|asr|transcri"
            + "|voice|speech|audio|image|kolors|flux|diffusion|video|t2v|i2v|ocr|moderation|guard");
    private static final Pattern LISTENERS = Pattern.compile("(?i)whisper|asr|transcri|sensevoice|paraformer|stt"
            + "|voxtral|parakeet");

    /** Those worth choosing and how they are shown. All of them can answer without thinking first. */
    static Map<String, String> known(Service.Kind kind, Resources texts) {
        Map<String, String> known = new LinkedHashMap<>();
        switch (kind) {
            case DEEPSEEK:
                known.put(Service.DEEPSEEK_MODEL, texts.getString(R.string.model_usual, "DeepSeek V4.1 Flash"));
                known.put("deepseek-v4-pro", texts.getString(R.string.model_dearer, "DeepSeek V4 Pro"));
                break;
            case QWEN:
                known.put(Service.QWEN_MODEL, texts.getString(R.string.model_usual, "Qwen3.8 Flash"));
                known.put("qwen3.7-plus", texts.getString(R.string.model_dearer, "Qwen3.7 Plus"));
                known.put("qwen4-max", texts.getString(R.string.model_dearest, "Qwen4 Max"));
                break;
            case OPENROUTER:
                known.put(Service.GEMMA, "Gemma 4");
                known.put(Service.DEEPSEEK, "DeepSeek V4.1 Flash");
                known.put(Service.LUNA, "GPT-6 Luna");
                break;
            default:
        }
        return known;
    }

    static Service.Outgoing request(String base, String key) {
        return new Service.Outgoing(base + "/models", key, "", null, Service.isNearby(base));
    }

    /** Comes back on the main thread. */
    static void ask(Service.Outgoing from, boolean speech, Listed listed) {
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            List<String> names = null;
            Failure failure = null;
            try {
                names = new Http().ask(from, ANSWER_MS, (status, body) -> read(status, body, speech));
            } catch (Failure failed) {
                failure = failed;
            } catch (RuntimeException broken) {
                failure = new Failure(Failure.Why.NETWORK, 0, String.valueOf(broken));
            }
            List<String> result = names;
            Failure why = failure;
            main.post(() -> listed.done(result, why));
        }, "models").start();
    }

    /** The names in an answer, first those that seem made for the work. */
    static List<String> read(int status, byte[] body, boolean speech) throws Failure {
        if (status != 200) throw Answer.refusal(status, body);
        Object data;
        try {
            data = Json.parse(body);
        } catch (Json.Invalid notJson) {
            throw new Failure(Failure.Why.ANSWER);
        }
        // A few services leave out the object around the list
        List<Object> all = Json.array(Json.array(data) == null ? Json.get(data, "data") : data);
        Set<String> names = new LinkedHashSet<>();
        if (all != null) {
            for (Object one : all) {
                Object name = Json.get(one, "id");
                if (name instanceof String && !((String) name).isEmpty()) names.add((String) name);
            }
        }
        if (names.isEmpty()) throw new Failure(Failure.Why.ANSWER);
        List<String> sorted = new ArrayList<>(names);
        sorted.sort(Comparator.comparing((String name) ->
                        speech ? !LISTENERS.matcher(name).find() : NO_TRANSLATORS.matcher(name).find())
                .thenComparing(String.CASE_INSENSITIVE_ORDER));
        return sorted;
    }

    private Models() {
    }
}
