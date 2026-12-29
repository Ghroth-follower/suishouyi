package app.suishouyi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Text rules PuriPuly shares between translation and chatbox. */
final class Texts {
    private static final int TAB = 8;

    /** Unicode white space, plus the four separators Python also strips. */
    static boolean isSpace(int c) {
        return c >= 0x09 && c <= 0x0d || c >= 0x1c && c <= 0x20 || c == 0x85 || c == 0xa0
                || c == 0x1680 || c >= 0x2000 && c <= 0x200a || c == 0x2028 || c == 0x2029
                || c == 0x202f || c == 0x205f || c == 0x3000;
    }

    static String strip(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && isSpace(text.charAt(start))) start++;
        while (end > start && isSpace(text.charAt(end - 1))) end--;
        return text.substring(start, end);
    }

    /** False for a line of only marks, which has nothing to translate. */
    static boolean hasWords(String text) {
        return text.codePoints().anyMatch(c -> {
            if (Character.isAlphabetic(c)) return true;
            int type = Character.getType(c);
            return type == Character.DECIMAL_DIGIT_NUMBER || type == Character.LETTER_NUMBER
                    || type == Character.OTHER_NUMBER;
        });
    }

    static int length(String text) {
        return text.codePointCount(0, text.length());
    }

    /** Spoken words with the spaces they need between typed ones, by PuriPuly's rule for joining speech. */
    static String between(String before, String words, String after) {
        return gap(before, words) + words + gap(words, after);
    }

    private static String gap(String left, String right) {
        if (left.isEmpty() || right.isEmpty()) return "";
        int last = left.codePointBefore(left.length());
        int first = right.codePointAt(0);
        boolean closes = ",.!?;:)]}%”’…".indexOf(first) >= 0;
        return closes || isSpace(last) || isSpace(first) || isUnspaced(last) || isUnspaced(first) ? "" : " ";
    }

    /** Letters and marks of languages that do not put spaces between words. */
    private static boolean isUnspaced(int c) {
        return c >= 0xe00 && c <= 0xe7f || c >= 0x3000 && c <= 0x312f || c >= 0x31a0 && c <= 0x31ff
                || c >= 0x3400 && c <= 0x9fff || c >= 0xf900 && c <= 0xfaff || c >= 0xff00 && c <= 0xff9f
                || c >= 0x20000 && c <= 0x3ffff;
    }

    /** What the chatbox shows one after another, wrapped as Python's textwrap does. */
    static List<String> pages(String text, int width) {
        if (length(text) <= width) return Collections.singletonList(text);
        List<String> chunks = chunks(expandTabs(text));
        List<String> pages = new ArrayList<>();
        int next = 0;
        while (next < chunks.size()) {
            List<String> line = new ArrayList<>();
            int filled = 0;
            if (!pages.isEmpty() && strip(chunks.get(next)).isEmpty()) next++;
            while (next < chunks.size() && filled + length(chunks.get(next)) <= width) {
                filled += length(chunks.get(next));
                line.add(chunks.get(next++));
            }
            if (filled < width && next < chunks.size() && length(chunks.get(next)) > width) {
                String chunk = chunks.get(next);
                int cut = chunk.offsetByCodePoints(0, width - filled);
                line.add(chunk.substring(0, cut));
                chunks.set(next, chunk.substring(cut));
            }
            if (!line.isEmpty() && strip(line.get(line.size() - 1)).isEmpty()) {
                line.remove(line.size() - 1);
            }
            if (!line.isEmpty()) pages.add(String.join("", line));
        }
        return pages;
    }

    private static boolean breaks(char c) {
        return c >= 0x09 && c <= 0x0d || c == ' ';
    }

    /** Runs of white space and runs of everything else, in turn. */
    private static List<String> chunks(String text) {
        List<String> chunks = new ArrayList<>();
        int start = 0;
        for (int i = 1; i <= text.length(); i++) {
            if (i == text.length() || breaks(text.charAt(i)) != breaks(text.charAt(start))) {
                chunks.add(text.substring(start, i));
                start = i;
            }
        }
        return chunks;
    }

    private static String expandTabs(String text) {
        if (text.indexOf('\t') < 0) return text;
        StringBuilder out = new StringBuilder();
        int column = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\t') {
                do out.append(' '); while (++column % TAB != 0);
                continue;
            }
            out.append(c);
            if (c == '\n' || c == '\r') column = 0;
            else if (!Character.isLowSurrogate(c)) column++;
        }
        return out.toString();
    }

    private Texts() {
    }
}
