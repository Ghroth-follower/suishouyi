package app.suishouyi;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * The messages PuriPuly sends for a line its user typed. The files under resources/puripuly are
 * its own, unchanged.
 */
final class Prompt {
    /** An earlier line, and what it became. */
    static final class Earlier {
        final String text;
        final String target;
        final String translation;

        Earlier(String text, String target, String translation) {
            this.text = text;
            this.target = target;
            this.translation = translation;
        }
    }

    private static final String CHANNEL = "self";
    private static final String COMPLETE = "${completeSourceOnly}";
    private static final String END_COMPLETE = "${endCompleteSourceOnly}";

    static String system(boolean luna, String source, String target) {
        String template = read(luna ? "translation_prompt_luna" : "translation_prompt");
        boolean auto = source.equals(Languages.AUTO);
        String sourceName = auto ? "<input>" : Languages.name(source);
        String targetName = Languages.name(target);
        String text = template
                .replace(COMPLETE, "")
                .replace(END_COMPLETE, "")
                .replace("${targetLanguageRulesSection}", rules(targetName))
                .replace("${translationExamplesSection}", "")
                .replace("${peerContinuationSection}", "")
                .replace("${peerProvisionalSection}", "")
                .replace("${sourceLanguageSetting}", auto ? "Unspecified" : sourceName)
                .replace("${sourceTextRef}", auto ? sourceName : "the " + sourceName + " text")
                .replace("${inputChannel}", CHANNEL)
                .replace("${sourceName}", sourceName)
                .replace("${targetName}", targetName);
        while (text.contains("\n\n\n")) text = text.replace("\n\n\n", "\n\n");
        return text;
    }

    static String user(String text, List<Earlier> earlier, String target) {
        StringBuilder out = new StringBuilder();
        for (Earlier line : earlier) {
            out.append(out.length() == 0 ? "<context>\n" : "\n").append("- [").append(CHANNEL).append("] ");
            quote(line.text, out);
            if (!line.translation.isEmpty() && line.target.equals(target)) {
                out.append(" => ");
                quote(line.translation, out);
            }
        }
        if (out.length() > 0) out.append("\n</context>\n\n");
        return out.append("<input>\n").append(text).append("\n</input>").toString();
    }

    private static String rules(String targetName) {
        String name = targetName.startsWith("Chinese") ? "chinese" : targetName.toLowerCase(Locale.ROOT);
        String rules = read("rules/" + name);
        return rules.isEmpty() ? "" : "### Target language Rules\n" + rules + "\n\n";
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
                    if (c < 0x20 || c == '<' || c == '>' || c == '&' || c == 0x2028 || c == 0x2029
                            || c >= 0x7f && c <= 0x9f) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        out.append('"');
    }

    /** A bundled file, or an empty text when there is none. */
    private static String read(String name) {
        try (InputStream in = Prompt.class.getResourceAsStream("/puripuly/" + name + ".md")) {
            if (in == null) return "";
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int read; (read = in.read(buffer)) > 0; ) out.write(buffer, 0, read);
            String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
            return Texts.strip(text.replace("\r\n", "\n"));
        } catch (IOException broken) {
            throw new IllegalStateException(broken);
        }
    }

    private Prompt() {
    }
}
