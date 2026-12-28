package app.suishouyi;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class MemoryTest {
    private static final long MINUTE = 60_000;
    private final List<Line> lines = new ArrayList<>();

    private Line line(long minute, String text, String source, String target, String translation, Line.State state) {
        Line line = new Line(minute * MINUTE, text, source, target);
        line.translation = translation;
        line.state = state;
        lines.add(line);
        return line;
    }

    private String before(Line line, int most, int minutes) {
        StringBuilder texts = new StringBuilder();
        for (Prompt.Earlier one : Memory.before(line, lines, most, minutes * MINUTE)) texts.append(one.text).append(" ");
        return texts.toString().trim();
    }

    @Test
    public void onlyRecentLinesInTheSameLanguageCount() {
        line(0, "太久以前", "zh-CN", "en", "too old", Line.State.SENT);
        line(5, "第一句", "zh-CN", "en", "first", Line.State.SENT);
        line(6, "English", "en", "ja", "英語", Line.State.SENT);
        line(6, "嗯", "zh-CN", "en", "mm", Line.State.SENT);
        line(7, "没翻译出来", "zh-CN", "en", "", Line.State.UNTRANSLATED);
        line(8, "直接发的原文", "zh-CN", "", "", Line.State.SENT);
        line(9, "没发出去", "zh-CN", "ja", "送れなかった", Line.State.UNSENT);
        Line now = line(12, "现在这句", "zh-CN", "en", "", Line.State.WORKING);
        line(13, "后面的", "zh-CN", "en", "", Line.State.WORKING);
        assertEquals("第一句 直接发的原文 没发出去", before(now, 8, 10));
        assertEquals("直接发的原文 没发出去", before(now, 2, 10));
        assertEquals("没发出去", before(now, 8, 4));
        assertEquals("", before(now, 0, 10));
        Line auto = new Line(12 * MINUTE, "自动", Languages.AUTO, "en");
        lines.add(auto);
        assertEquals("第一句 English 直接发的原文 没发出去", before(auto, 8, 10));
    }

    @Test
    public void linesComeBackAsTheyWere() throws Exception {
        Line saved = line(3, "引号\"和\n换行", "zh-CN", "en", "quote", Line.State.SENT);
        Line loaded = Line.load(Json.parse(Json.write(saved.save())));
        assertEquals(Json.write(saved.save()), Json.write(loaded.save()));
        // The app was closed halfway
        saved.state = Line.State.WORKING;
        assertEquals(Line.State.UNSENT, Line.load(Json.parse(Json.write(saved.save()))).state);
        saved.translation = "";
        assertEquals(Line.State.UNTRANSLATED, Line.load(Json.parse(Json.write(saved.save()))).state);
    }
}
