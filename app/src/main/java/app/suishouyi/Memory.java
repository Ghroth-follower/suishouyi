package app.suishouyi;

import java.util.ArrayList;
import java.util.List;

/** Picks the earlier lines a translation gets to see, by PuriPuly's rules. */
final class Memory {
    private static final int SHORTEST = 2;

    /**
     * The last lines before this one, oldest first. Only lines in the same language count, unless
     * the language is left to the model. A line without a translation counts once it was sent.
     */
    static List<Prompt.Earlier> before(Line line, List<Line> lines, int most, long millis) {
        List<Prompt.Earlier> earlier = new ArrayList<>();
        for (int i = lines.indexOf(line) - 1; i >= 0 && earlier.size() < most; i--) {
            Line one = lines.get(i);
            if (line.time - one.time >= millis) break;
            boolean said = !one.translation.isEmpty() || one.state == Line.State.SENT;
            boolean readable = line.source.equals(Languages.AUTO) || one.source.equals(line.source);
            if (said && readable && Texts.length(one.text) >= SHORTEST) {
                earlier.add(0, new Prompt.Earlier(one.text, one.target, one.translation));
            }
        }
        return earlier;
    }

    private Memory() {
    }
}
