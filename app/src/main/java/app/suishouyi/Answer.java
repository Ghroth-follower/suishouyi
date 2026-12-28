package app.suishouyi;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Reads the translation out of an answer, as strictly as PuriPuly does. */
final class Answer {
    private static final Pattern THOUGHT =
            Pattern.compile("(?i)</?(?:think|analysis|reasoning)(?:\\s|>)|<\\|");
    private static final int LONGEST_DETAIL = 200;

    static String read(Service.Kind kind, int status, byte[] body) throws Failure {
        if (status != 200) throw refusal(status, body);
        Object data;
        try {
            data = Json.parse(body);
        } catch (Json.Invalid notJson) {
            throw new Failure(Failure.Why.ANSWER);
        }
        String text = kind == Service.Kind.INDEX ? strict(data) : first(data, kind != Service.Kind.QWEN);
        if (text == null) throw new Failure(Failure.Why.ANSWER);
        return text;
    }

    private static String first(Object data, boolean limited) throws Failure {
        List<Object> choices = Json.array(Json.get(data, "choices"));
        if (choices == null || choices.isEmpty()) return null;
        for (Object choice : choices) {
            if (limited && "length".equals(Json.get(choice, "finish_reason"))) {
                throw new Failure(Failure.Why.LONG);
            }
        }
        Object content = Json.get(choices.get(0), "message", "content");
        if (content instanceof String) return orNull(Texts.strip((String) content));
        if (Json.array(content) == null) return null;
        List<String> texts = new ArrayList<>();
        for (Object part : Json.array(content)) {
            Object text = Json.get(part, "text");
            if (text instanceof String && !Texts.strip((String) text).isEmpty()) {
                texts.add(Texts.strip((String) text));
            }
        }
        return orNull(String.join("\n", texts));
    }

    /** The free models may show their thoughts or stop early, so nothing unusual passes. */
    private static String strict(Object data) throws Failure {
        List<Object> choices = Json.array(Json.get(data, "choices"));
        if (choices == null || choices.size() != 1) return null;
        Object reason = Json.get(choices.get(0), "finish_reason");
        if ("length".equals(reason)) throw new Failure(Failure.Why.LONG);
        if (!"stop".equals(reason)) return null;
        Object message = Json.get(choices.get(0), "message");
        if (!"assistant".equals(Json.get(message, "role"))) return null;
        for (String unexpected : new String[]{"tool_calls", "function_call", "refusal"}) {
            if (present(Json.get(message, unexpected))) return null;
        }
        Object content = Json.get(message, "content");
        if (Json.array(content) != null) {
            List<String> texts = new ArrayList<>();
            for (Object part : Json.array(content)) {
                Object text = Json.get(part, "text");
                if (!"text".equals(Json.get(part, "type")) || !(text instanceof String)) return null;
                texts.add((String) text);
            }
            content = String.join("\n", texts);
        }
        if (!(content instanceof String) || THOUGHT.matcher((String) content).find()) return null;
        return orNull(Texts.strip((String) content));
    }

    private static boolean present(Object value) {
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof Number) return ((Number) value).doubleValue() != 0;
        if (value instanceof String) return !((String) value).isEmpty();
        if (Json.array(value) != null) return !Json.array(value).isEmpty();
        return value != null && !Json.object(value).isEmpty();
    }

    private static String orNull(String text) {
        return text.isEmpty() ? null : text;
    }

    private static Failure refusal(int status, byte[] body) {
        Object error = null;
        try {
            Object data = Json.parse(body);
            error = Json.get(data, "error");
            if (error == null) error = data;
        } catch (Json.Invalid notJson) {
            // The status alone has to do
        }
        Object message = error instanceof String ? error : Json.get(error, "message");
        String detail = message instanceof String ? Texts.strip((String) message) : "";
        if (Texts.length(detail) > LONGEST_DETAIL) {
            detail = detail.substring(0, detail.offsetByCodePoints(0, LONGEST_DETAIL)) + "…";
        }
        return new Failure(why(status, String.valueOf(Json.get(error, "code"))), status, detail);
    }

    private static Failure.Why why(int status, String code) {
        if (status >= 500) return Failure.Why.SERVER;
        // Alibaba reports an overdue account as a bad request
        if (code.equals("insufficient_quota") || code.equals("billing_hard_limit_reached")
                || code.equals("Arrearage")) {
            return Failure.Why.BALANCE;
        }
        switch (status) {
            case 401: return Failure.Why.KEY;
            case 402: return Failure.Why.BALANCE;
            case 403: return Failure.Why.DENIED;
            case 404: return Failure.Why.MISSING;
            case 408: return Failure.Why.TIMEOUT;
            case 413: return Failure.Why.LONG;
            case 429: return Failure.Why.LIMIT;
            default: return Failure.Why.REFUSED;
        }
    }

    private Answer() {
    }
}
