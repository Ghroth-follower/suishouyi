package app.suishouyi;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/** The two messages VRChat's chatbox takes. */
final class Osc {
    /** Shown at once instead of put on the keyboard, and without the notification sound. */
    static byte[] chatbox(String text) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        string("/chatbox/input", out);
        string(",sTF", out);
        string(text, out);
        return out.toByteArray();
    }

    static byte[] typing(boolean typing) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        string("/chatbox/typing", out);
        string(typing ? ",T" : ",F", out);
        return out.toByteArray();
    }

    /** Zero-terminated and padded to four bytes. */
    private static void string(String text, ByteArrayOutputStream out) {
        // A zero inside would end the text early
        byte[] bytes = text.replace("\0", "").getBytes(StandardCharsets.UTF_8);
        out.write(bytes, 0, bytes.length);
        do out.write(0); while (out.size() % 4 != 0);
    }

    private Osc() {
    }
}
