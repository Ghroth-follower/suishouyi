package app.suishouyi;

import java.util.Map;

/** A line the user typed and what became of it. */
final class Line {
    enum State {
        /** Waiting for its translation, or for its turn. */
        WORKING,
        SENT,
        /** The service gave no translation. Nothing was sent. */
        UNTRANSLATED,
        /** Ready, but it did not leave the phone. */
        UNSENT
    }

    final long time;
    final String text;
    /** Language codes. An empty target sends the text as typed. */
    final String source;
    String target;
    String translation = "";
    State state = State.WORKING;
    /** For the user. Empty when the app was closed before the line was done. */
    String problem = "";

    Line(long time, String text, String source, String target) {
        this.time = time;
        this.text = text;
        this.source = source;
        this.target = target;
    }

    /** What the others see. */
    String shown() {
        return translation.isEmpty() ? text : translation;
    }

    Map<String, Object> save() {
        return Json.map("time", time, "text", text, "source", source, "target", target,
                "translation", translation, "state", state.name(), "problem", problem);
    }

    static Line load(Object saved) {
        Line line = new Line((Long) Json.get(saved, "time"), (String) Json.get(saved, "text"),
                (String) Json.get(saved, "source"), (String) Json.get(saved, "target"));
        line.translation = (String) Json.get(saved, "translation");
        line.state = State.valueOf((String) Json.get(saved, "state"));
        line.problem = (String) Json.get(saved, "problem");
        if (line.state == State.WORKING) {
            line.state = line.translation.isEmpty() ? State.UNTRANSLATED : State.UNSENT;
        }
        return line;
    }
}
