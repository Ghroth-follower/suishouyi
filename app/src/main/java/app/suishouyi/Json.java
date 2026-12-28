package app.suishouyi;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Strict JSON that keeps the order of keys. Values are Map, List, String, Long, Double, Boolean
 * and null.
 */
final class Json {
    static final class Invalid extends Exception {
        Invalid(String message) {
            super(message);
        }
    }

    private static final int DEEPEST = 100;

    private final String text;
    private int at;

    private Json(String text) {
        this.text = text;
    }

    static Object parse(byte[] body) throws Invalid {
        int start = body.length > 2 && body[0] == (byte) 0xef && body[1] == (byte) 0xbb
                && body[2] == (byte) 0xbf ? 3 : 0;
        try {
            return parse(StandardCharsets.UTF_8.newDecoder()
                    .decode(ByteBuffer.wrap(body, start, body.length - start)).toString());
        } catch (CharacterCodingException notText) {
            throw new Invalid("not UTF-8");
        }
    }

    static Object parse(String text) throws Invalid {
        Json reader = new Json(text);
        Object value = reader.value(0);
        reader.space();
        if (reader.at < text.length()) throw reader.wrong();
        return value;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> object(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    @SuppressWarnings("unchecked")
    static List<Object> array(Object value) {
        return value instanceof List ? (List<Object>) value : null;
    }

    /** The value at a path of keys, or null when any part of it is missing. */
    static Object get(Object value, String... path) {
        for (String key : path) {
            Map<String, Object> object = object(value);
            if (object == null) return null;
            value = object.get(key);
        }
        return value;
    }

    /** An object from keys and values in turn. */
    static Map<String, Object> map(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
        return map;
    }

    static String write(Object value) {
        StringBuilder out = new StringBuilder();
        write(value, out);
        return out.toString();
    }

    private static void write(Object value, StringBuilder out) {
        if (value instanceof Map) {
            char before = '{';
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                out.append(before);
                quote((String) entry.getKey(), out);
                out.append(':');
                write(entry.getValue(), out);
                before = ',';
            }
            out.append(before == '{' ? "{}" : "}");
        } else if (value instanceof List) {
            char before = '[';
            for (Object item : (List<?>) value) {
                out.append(before);
                write(item, out);
                before = ',';
            }
            out.append(before == '[' ? "[]" : "]");
        } else if (value instanceof String) {
            quote((String) value, out);
        } else {
            out.append(value);
        }
    }

    private static void quote(String text, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                case '\b': out.append("\\b"); break;
                case '\f': out.append("\\f"); break;
                default:
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
            }
        }
        out.append('"');
    }

    private Invalid wrong() {
        return new Invalid("unexpected input at " + at);
    }

    private void space() {
        while (at < text.length() && " \t\r\n".indexOf(text.charAt(at)) >= 0) at++;
    }

    private char next() throws Invalid {
        if (at >= text.length()) throw wrong();
        return text.charAt(at);
    }

    private boolean take(char wanted) {
        if (at >= text.length() || text.charAt(at) != wanted) return false;
        at++;
        return true;
    }

    private Object value(int depth) throws Invalid {
        if (depth > DEEPEST) throw wrong();
        space();
        char c = next();
        switch (c) {
            case '{': return object(depth);
            case '[': return array(depth);
            case '"': return string();
            case 't': return word("true", true);
            case 'f': return word("false", false);
            case 'n': return word("null", null);
            default: return number();
        }
    }

    private Object word(String word, Object value) throws Invalid {
        if (!text.startsWith(word, at)) throw wrong();
        at += word.length();
        return value;
    }

    private Map<String, Object> object(int depth) throws Invalid {
        Map<String, Object> object = new LinkedHashMap<>();
        at++;
        space();
        if (take('}')) return object;
        do {
            space();
            if (next() != '"') throw wrong();
            String key = string();
            space();
            if (!take(':')) throw wrong();
            object.put(key, value(depth + 1));
            space();
        } while (take(','));
        if (!take('}')) throw wrong();
        return object;
    }

    private List<Object> array(int depth) throws Invalid {
        List<Object> array = new ArrayList<>();
        at++;
        space();
        if (take(']')) return array;
        do {
            array.add(value(depth + 1));
            space();
        } while (take(','));
        if (!take(']')) throw wrong();
        return array;
    }

    private String string() throws Invalid {
        StringBuilder out = new StringBuilder();
        at++;
        while (true) {
            char c = next();
            at++;
            if (c == '"') break;
            if (c < 0x20) throw wrong();
            if (c != '\\') {
                out.append(c);
                continue;
            }
            char escaped = next();
            at++;
            switch (escaped) {
                case '"': case '\\': case '/': out.append(escaped); break;
                case 'b': out.append('\b'); break;
                case 'f': out.append('\f'); break;
                case 'n': out.append('\n'); break;
                case 'r': out.append('\r'); break;
                case 't': out.append('\t'); break;
                case 'u': out.append(unit()); break;
                default: throw wrong();
            }
        }
        for (int i = 0; i < out.length(); i++) {
            if (!Character.isSurrogate(out.charAt(i))) continue;
            if (i + 1 == out.length() || !Character.isSurrogatePair(out.charAt(i), out.charAt(i + 1))) {
                throw wrong();
            }
            i++;
        }
        return out.toString();
    }

    private char unit() throws Invalid {
        int unit = 0;
        for (int i = 0; i < 4; i++, at++) {
            int digit = next() < 0x80 ? Character.digit(next(), 16) : -1;
            if (digit < 0) throw wrong();
            unit = unit * 16 + digit;
        }
        return (char) unit;
    }

    private Object number() throws Invalid {
        int start = at;
        take('-');
        if (!take('0')) digits();
        boolean whole = true;
        if (take('.')) {
            digits();
            whole = false;
        }
        if (take('e') || take('E')) {
            if (!take('+')) take('-');
            digits();
            whole = false;
        }
        String number = text.substring(start, at);
        if (whole) {
            try {
                return Long.parseLong(number);
            } catch (NumberFormatException tooLong) {
                // Kept as a double below
            }
        }
        double value = Double.parseDouble(number);
        if (Double.isInfinite(value)) throw wrong();
        return value;
    }

    private void digits() throws Invalid {
        int start = at;
        while (at < text.length() && text.charAt(at) >= '0' && text.charAt(at) <= '9') at++;
        if (at == start) throw wrong();
    }
}
