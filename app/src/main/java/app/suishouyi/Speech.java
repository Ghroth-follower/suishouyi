package app.suishouyi;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;

/** A service that writes down a recording. Uploads are the same as PuriPuly's. */
final class Speech {
    enum Kind {
        /** The phone's own recognition, which is no service to ask. */
        PHONE,
        DEEPSEEK, QWEN, OPENAI, OPENROUTER, SILICONFLOW, CUSTOM;

        /** What the same key is good for, or null. */
        static Kind of(Service.Kind translating) {
            switch (translating) {
                case DEEPSEEK: return DEEPSEEK;
                case QWEN: return QWEN;
                case OPENAI: return OPENAI;
                case OPENROUTER: return OPENROUTER;
                default: return null;
            }
        }
    }

    static final String PATH = "/audio/transcriptions";
    private static final String QWEN_PATH = "/api/v1/services/aigc/multimodal-generation/generation";
    private static final String QWEN_MODEL = "qwen-audio-3.1-asr-flash";

    final Kind kind;
    final String url;
    final String key;
    final String model;

    private Speech(Kind kind, String url, String key, String model) {
        this.kind = kind;
        this.url = url;
        this.key = key;
        this.model = model;
    }

    static Speech known(Kind kind, String key, boolean qwenWorld) {
        switch (kind) {
            case DEEPSEEK:
                return new Speech(kind, Service.DEEPSEEK_BASE + "/v1/tools/asr", key, "");
            case QWEN:
                return new Speech(kind, "https://dashscope" + (qwenWorld ? "-intl" : "") + ".aliyuncs.com" + QWEN_PATH,
                        key, QWEN_MODEL);
            case OPENAI:
                return new Speech(kind, "https://api.openai.com/v1" + PATH, key, "gpt-transcribe");
            case OPENROUTER:
                return new Speech(kind, "https://openrouter.ai/api/v1" + PATH, key, "qwen/" + QWEN_MODEL);
            case SILICONFLOW:
                return new Speech(kind, "https://api.siliconflow.cn/v1" + PATH, key, "FunAudioLLM/SenseVoiceSmall");
            default:
                throw new IllegalArgumentException(kind.name());
        }
    }

    static Speech custom(String base, String key, String model) {
        return new Speech(Kind.CUSTOM, base.endsWith(PATH) ? base : versioned(base) + PATH, key, model);
    }

    /** As PuriPuly completes it, except that some services are past v1. */
    static String versioned(String base) {
        return base.matches(".*/v\\d+") ? base : base + "/v1";
    }

    /** The source is what the user speaks. */
    Service.Outgoing request(byte[] wav, String source) {
        String language = source.equals(Languages.AUTO) ? "" : source.split("-", 2)[0];
        if (kind == Kind.QWEN) return new Service.Outgoing(url, key, qwen(wav, language), false);
        String boundary = UUID.randomUUID().toString();
        ByteArrayOutputStream form = new ByteArrayOutputStream(wav.length + 1000);
        if (!model.isEmpty()) part(form, boundary, "name=\"model\"", model.getBytes(StandardCharsets.UTF_8));
        // DeepSeek and SenseVoice always find out by themselves
        if (!language.isEmpty() && kind != Kind.DEEPSEEK && kind != Kind.SILICONFLOW) {
            part(form, boundary, kind == Kind.OPENAI ? "name=\"languages[]\"" : "name=\"language\"",
                    language.getBytes(StandardCharsets.UTF_8));
        }
        part(form, boundary, "name=\"file\"; filename=\"speech.wav\"\r\nContent-Type: audio/wav", wav);
        put(form, "--" + boundary + "--\r\n");
        return new Service.Outgoing(url, key, "multipart/form-data; boundary=" + boundary, form.toByteArray(),
                kind == Kind.CUSTOM && Service.isNearby(url));
    }

    private Map<String, Object> qwen(byte[] wav, String language) {
        Map<String, Object> parameters = Json.map("format", "wav", "sample_rate", String.valueOf(Recording.RATE));
        // The only language here that it does not take as a hint
        if (!language.isEmpty() && !language.equals("uk")) {
            parameters.put("language_hints", Collections.singletonList(language));
        }
        String sound = "data:audio/wav;base64," + Base64.getEncoder().encodeToString(wav);
        return Json.map("model", model,
                "input", Json.map("messages", Collections.singletonList(Json.map("role", "user",
                        "content", Collections.singletonList(Json.map("type", "input_audio",
                                "input_audio", Json.map("data", sound)))))),
                "parameters", parameters);
    }

    private static void part(ByteArrayOutputStream form, String boundary, String about, byte[] value) {
        put(form, "--" + boundary + "\r\nContent-Disposition: form-data; " + about + "\r\n\r\n");
        form.write(value, 0, value.length);
        put(form, "\r\n");
    }

    private static void put(ByteArrayOutputStream form, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        form.write(bytes, 0, bytes.length);
    }

    /** What was said, or an empty text when nothing was understood. */
    String read(int status, byte[] body) throws Failure {
        if (status != 200) throw Answer.refusal(status, body);
        Object data;
        try {
            data = Json.parse(body);
        } catch (Json.Invalid notJson) {
            throw new Failure(Failure.Why.ANSWER);
        }
        Object text;
        if (kind == Kind.QWEN) {
            text = Json.get(data, "output", "text");
            if (text == null && Json.object(Json.get(data, "output")) != null) return "";
        } else {
            text = Json.get(data, "text");
            if (!(text instanceof String)) text = Json.get(data, "transcript");
            if (!(text instanceof String)) text = Json.get(data, "transcription", "text");
        }
        if (!(text instanceof String)) throw new Failure(Failure.Why.ANSWER);
        return clean((String) text);
    }

    /** SenseVoice notes moods and noises with tags and emoji. Nobody said those. */
    static String clean(String text) {
        StringBuilder said = new StringBuilder();
        text.replaceAll("<\\|[^|]*\\|>", "").codePoints()
                .filter(c -> !(c >= 0x1f000 && c <= 0x1faff || c >= 0x2600 && c <= 0x27bf || c == 0xfe0f))
                .forEach(said::appendCodePoint);
        return Texts.strip(said.toString());
    }
}
