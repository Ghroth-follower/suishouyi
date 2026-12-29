package app.suishouyi;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A translation service, asked with the same requests PuriPuly sends it. */
final class Service {
    enum Kind { INDEX, DEEPSEEK, QWEN, OPENAI, OPENROUTER, CUSTOM }

    static final class Outgoing {
        final String url;
        final String key;
        final String type;
        /** Null when there is only something to fetch. */
        final byte[] body;
        /** On this network, so no proxy is asked. */
        final boolean nearby;

        Outgoing(String url, String key, String type, byte[] body, boolean nearby) {
            this.url = url;
            this.key = key;
            this.type = type;
            this.body = body;
            this.nearby = nearby;
        }

        Outgoing(String url, String key, Map<String, Object> body, boolean nearby) {
            this(url, key, "application/json", Json.write(body).getBytes(StandardCharsets.UTF_8), nearby);
        }
    }

    static final String DEEPSEEK_BASE = "https://api.deepseek.com";
    static final String DEEPSEEK_MODEL = "deepseek-flash";
    static final String QWEN_MODEL = "qwen3.8-flash";
    static final String QWEN_CHINA = "https://dashscope.aliyuncs.com/compatible-mode/v1";
    static final String QWEN_WORLD = "https://dashscope-intl.aliyuncs.com/compatible-mode/v1";
    static final String GEMMA = "gemma";
    static final String DEEPSEEK = "deepseek";
    static final String LUNA = "luna";

    private static final String INDEX_URL = "https://index-translate.bilibili.com/v1/chat/completions";
    private static final String OPENAI_URL = "https://api.openai.com/v1/chat/completions";
    private static final String OPENROUTER_URL = "https://openrouter.ai/api/v1/chat/completions";
    private static final String[] INDEX_MODELS = {"Index-Translate-35B-A3B", "Index-Translate-9B"};
    private static final double TEMPERATURE = 0.6;
    private static final int OPENROUTER_TOKENS = 100;

    private static final List<String> RESERVED = Arrays.asList("model", "messages", "stream", "tools",
            "tool_choice", "functions", "function_call", "max_tokens", "api_key", "authorization",
            "headers", "token", "secret", "password");
    private static final Pattern BASE = Pattern.compile(
            "(?i)(https?)://((\\[[0-9a-f:.]+\\]|[^\\s/?#@:\\[\\]]+)(?::(\\d{1,5}))?)(/[^?#]*)?");

    final Kind kind;
    final String key;
    /** For OpenRouter one of {@link #GEMMA}, {@link #DEEPSEEK} and {@link #LUNA}. */
    final String model;
    final String base;
    final Map<String, Object> extra;

    Service(Kind kind, String key, String model, String base, Map<String, Object> extra) {
        this.kind = kind;
        this.key = key;
        this.model = model;
        this.base = base;
        this.extra = extra;
    }

    static Service index() {
        return new Service(Kind.INDEX, "", "", "", Collections.emptyMap());
    }

    /** Lines sent with equal ids share what is known about slow routes. */
    String id() {
        return kind + " " + model + " " + base;
    }

    boolean luna() {
        return kind == Kind.OPENAI || kind == Kind.OPENROUTER && model.equals(LUNA);
    }

    Race.Plan plan() {
        switch (kind) {
            case INDEX: return Race.LARGE_THEN_SMALL;
            case CUSTOM: return Race.SINGLE;
            case OPENROUTER:
                return model.equals(LUNA) ? Race.LAST_RESORT
                        : model.equals(DEEPSEEK) ? Race.THREE_ROUTES : Race.TWO_ROUTES;
            default: return Race.HEDGED;
        }
    }

    /** The text is what the user message asks to translate. */
    Outgoing request(int endpoint, String system, String user, String text) {
        switch (kind) {
            case INDEX:
                return new Outgoing(INDEX_URL, "", Json.map(
                        "model", INDEX_MODELS[endpoint],
                        "messages", messages(system, user),
                        "temperature", 0,
                        "chat_template_kwargs", Json.map("enable_thinking", false),
                        "max_tokens", 2048,
                        "stream", false), false);
            case DEEPSEEK:
                return new Outgoing(DEEPSEEK_BASE + "/chat/completions", key, Json.map(
                        "model", model,
                        "messages", messages(system, user),
                        "thinking", Json.map("type", "disabled"),
                        "temperature", TEMPERATURE), false);
            case QWEN:
                return new Outgoing(base + "/chat/completions", key, Json.map(
                        "model", model,
                        "messages", messages(system, user),
                        "enable_thinking", false,
                        "temperature", TEMPERATURE), false);
            case OPENAI:
                return new Outgoing(OPENAI_URL, key, Json.map(
                        "model", model,
                        "messages", messages(cached(system), user),
                        "reasoning_effort", "none",
                        "temperature", TEMPERATURE,
                        "prompt_cache_options", cacheOptions()), false);
            case OPENROUTER:
                return new Outgoing(OPENROUTER_URL, key, openRouter(endpoint, system, user, text), false);
            default:
                Map<String, Object> body = Json.map(
                        "model", model,
                        "messages", messages(system, user),
                        "stream", false);
                body.putAll(extra);
                return new Outgoing(base + "/chat/completions", key, body, isNearby(base));
        }
    }

    private Map<String, Object> openRouter(int endpoint, String system, String user, String text) {
        boolean luna = model.equals(LUNA) && endpoint == 0;
        // PuriPuly always allows 100 tokens, enough for spoken lines but not for long typed ones
        int tokens = Math.max(OPENROUTER_TOKENS, 3 * Texts.length(text));
        Map<String, Object> body = Json.map(
                "messages", messages(luna ? cached(system) : system, user),
                "reasoning", Json.map("effort", "none"),
                "temperature", TEMPERATURE,
                "provider", null,
                "max_tokens", tokens);
        if (luna) {
            body.put("provider", Json.map("sort", "latency", "allow_fallbacks", true,
                    "ignore", Arrays.asList("venice", "deepinfra", "google-vertex")));
            body.put("prompt_cache_options", cacheOptions());
            body.put("model", "openai/gpt-6-luna");
        } else if (model.equals(LUNA)) {
            body.put("provider", only("modelrun"));
            body.put("model", "google/gemma-4-31b-it");
        } else if (model.equals(DEEPSEEK)) {
            body.put("provider", only(new String[]{"inference-net/fp8", "wafer/us", "deepseek"}[endpoint]));
            body.put("model", "deepseek/deepseek-v4.1-flash-1214");
        } else if (endpoint < 2) {
            body.put("provider", fastest(0.39, "makora", "deepinfra/fp8", "kt"));
            body.put("models", Arrays.asList("google/gemma-4-26b-a4b-it", "google/gemma-4-31b-it"));
        } else {
            body.put("provider", fastest(0.41, "friendli", "akashml/fp4"));
            body.put("models", Arrays.asList("google/gemma-4-31b-it", "google/gemma-4-26b-a4b-it"));
        }
        return body;
    }

    private static Map<String, Object> only(String provider) {
        return Json.map("only", Collections.singletonList(provider), "allow_fallbacks", false);
    }

    private static Map<String, Object> fastest(double price, String... providers) {
        return Json.map("only", Arrays.asList(providers),
                "max_price", Json.map("prompt", 0.19, "completion", price),
                "sort", Json.map("by", "latency", "partition", "none"),
                "allow_fallbacks", true);
    }

    private static List<Object> messages(Object system, String user) {
        return Arrays.asList(Json.map("role", "system", "content", system),
                Json.map("role", "user", "content", user));
    }

    private static List<Object> cached(String system) {
        return Collections.singletonList(Json.map("type", "text", "text", system,
                "prompt_cache_breakpoint", Json.map("mode", "explicit")));
    }

    private static Map<String, Object> cacheOptions() {
        return Json.map("mode", "explicit", "ttl", "30m");
    }

    /** The address up to and without /chat/completions, or null when it is not one. */
    static String base(String address) {
        Matcher found = BASE.matcher(Texts.strip(address));
        if (!found.matches()) return null;
        if (found.group(4) != null && Integer.parseInt(found.group(4)) > 65535) return null;
        String path = found.group(5) == null ? "" : found.group(5);
        while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
        return found.group(1).toLowerCase(Locale.ROOT) + "://" + found.group(2) + path;
    }

    /** Extra fields for a custom service, or null when the text is no usable object. */
    static Map<String, Object> extra(String text) {
        if (Texts.strip(text).isEmpty()) return Collections.emptyMap();
        try {
            Map<String, Object> extra = Json.object(Json.parse(text));
            if (extra == null) return null;
            for (String field : extra.keySet()) {
                if (RESERVED.contains(field.toLowerCase(Locale.ROOT))) return null;
            }
            return extra;
        } catch (Json.Invalid invalid) {
            return null;
        }
    }

    /** Whether a key may go there without encryption. */
    static boolean isNearby(String base) {
        Matcher found = BASE.matcher(base);
        if (!found.matches()) return false;
        String host = found.group(3).toLowerCase(Locale.ROOT);
        if (host.startsWith("[")) {
            return host.equals("[::1]") || host.matches("\\[f[cd].*") || host.matches("\\[fe[89ab].*");
        }
        if (host.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) {
            return host.matches("(127|10)\\..*|192\\.168\\..*|169\\.254\\..*|172\\.(1[6-9]|2\\d|3[01])\\..*");
        }
        return !host.contains(".") || host.endsWith(".local") || host.endsWith(".lan");
    }
}
