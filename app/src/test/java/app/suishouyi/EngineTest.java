package app.suishouyi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.Arrays;
import java.util.Collections;
import java.util.function.BooleanSupplier;

/** From the typed line to the packets VRChat gets. */
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "zh-rCN")
public class EngineTest {
    private Fakes.Vrchat vrchat;
    private Fakes.Chat chat;
    private Engine engine;

    static void await(BooleanSupplier done) throws InterruptedException {
        long end = System.nanoTime() + 20_000_000_000L;
        while (true) {
            shadowOf(Looper.getMainLooper()).idle();
            if (done.getAsBoolean()) return;
            assertTrue("took too long", System.nanoTime() < end);
            Thread.sleep(5);
        }
    }

    /** As after the app was closed and opened again. */
    static Engine restart() {
        ReflectionHelpers.setStaticField(Engine.class, "only", null);
        return Engine.of((Application) RuntimeEnvironment.getApplication());
    }

    static void use(Store store, Fakes.Chat chat) {
        store.setKind(Service.Kind.CUSTOM);
        store.set("CUSTOM.base", chat.base());
        store.set("CUSTOM.model", "model");
    }

    @Before
    public void start() throws Exception {
        vrchat = new Fakes.Vrchat();
        chat = new Fakes.Chat((number, request) -> {
            String text = Fakes.Chat.user(request);
            text = text.substring(text.lastIndexOf("<input>\n") + 8, text.lastIndexOf("\n</input>"));
            if (text.startsWith("慢")) Thread.sleep(700);
            return text.startsWith("坏") ? "503 {}" : Fakes.Chat.answer("T(" + text + ")");
        });
        engine = restart();
        use(engine.store, chat);
        engine.store.set("pc.address", "127.0.0.1");
        engine.store.set("pc.port", vrchat.port());
        engine.aim();
    }

    @After
    public void stop() throws Exception {
        vrchat.close();
        chat.close();
    }

    private Line submit(String text) {
        engine.submit(text);
        return engine.lines.get(engine.lines.size() - 1);
    }

    private void settled() throws InterruptedException {
        await(() -> engine.lines.stream().noneMatch(line -> line.state == Line.State.WORKING));
    }

    @Test
    public void quickLinesKeepTheirOrderAndSeeEachOther() throws Exception {
        submit("慢的第一句");
        submit("第二句");
        submit("第三句");
        settled();
        assertEquals(Arrays.asList("T(慢的第一句)", "T(第二句)", "T(第三句)"), vrchat.chatbox(3, 2000));
        assertEquals("<context>\n- [self] \"慢的第一句\" => \"T(慢的第一句)\"\n- [self] \"第二句\" => \"T(第二句)\"\n</context>\n\n"
                + "<input>\n第三句\n</input>", Fakes.Chat.user(chat.requests.get(2)));
        for (Line line : engine.lines) assertEquals(Line.State.SENT, line.state);
        assertEquals("/chatbox/typing true", vrchat.heard.get(0));
        await(() -> vrchat.heard.get(vrchat.heard.size() - 1).equals("/chatbox/typing false"));
    }

    @Test
    public void originalsGoOutUntouchedAndAreRemembered() throws Exception {
        engine.store.choose(Languages.ORIGINAL);
        submit("  我刚买了新头显  ");
        engine.store.choose("ja");
        submit("它很清晰");
        submit("^_^ !!!");
        settled();
        assertEquals(Arrays.asList("我刚买了新头显", "T(它很清晰)", "^_^ !!!"), vrchat.chatbox(3, 2000));
        assertEquals(1, chat.requests.size());
        assertEquals("<context>\n- [self] \"我刚买了新头显\"\n</context>\n\n<input>\n它很清晰\n</input>",
                Fakes.Chat.user(chat.requests.get(0)));
        String system = (String) Json.get(Json.array(Json.get(chat.requests.get(0), "messages")).get(0), "content");
        assertEquals(Prompt.system(false, "zh-CN", "ja"), system);
    }

    @Test
    public void aFailedLineWaitsForADecisionWhileOthersGoOn() throws Exception {
        Line bad = submit("坏的");
        Line good = submit("好的");
        settled();
        assertEquals(Line.State.UNTRANSLATED, bad.state);
        assertEquals("服务暂时出错", bad.problem);
        assertEquals(Line.State.SENT, good.state);
        assertEquals(Collections.singletonList("T(好的)"), vrchat.chatbox(1, 2000));
        engine.retry(bad);
        settled();
        assertEquals(Line.State.UNTRANSLATED, bad.state);
        engine.sendOriginal(bad);
        settled();
        assertEquals(Line.State.SENT, bad.state);
        assertEquals(Arrays.asList("T(好的)", "坏的"), vrchat.chatbox(2, 2000));
    }

    @Test
    public void withoutAPcTheTranslationIsKept() throws Exception {
        engine.store.set("pc.address", "");
        engine.aim();
        Line line = submit("在吗");
        settled();
        assertEquals(Line.State.UNSENT, line.state);
        assertEquals("还没找到电脑", line.problem);
        assertEquals("T(在吗)", line.translation);
        engine.found.add(new Discovery.Found("192.168.1.5", 9000));
        engine.found.add(new Discovery.Found("127.0.0.1", vrchat.port()));
        engine.retry(line);
        settled();
        assertEquals("找到不止一台电脑，先点上面选一台", line.problem);
        engine.choose(engine.found.get(1));
        engine.store.set("pc.port", 0);
        engine.aim();
        engine.retry(line);
        settled();
        assertEquals(Line.State.SENT, line.state);
        assertEquals(Collections.singletonList("T(在吗)"), vrchat.chatbox(1, 2000));
        assertEquals("not translated twice", 1, chat.requests.size());
    }

    @Test
    public void theFirstLineWaitsUntilThePcIsFound() throws Exception {
        assumeFalse("this machine has no network", Discovery.interfaces().isEmpty());
        engine.store.set("pc.address", "");
        engine.store.set("pc.port", 0);
        engine.aim();
        Engine.Watcher watcher = () -> { };
        try (Fakes.Mdns pc = new Fakes.Mdns(vrchat.port(), true)) {
            engine.watch(watcher);
            Line line = submit("刚打开就发");
            settled();
            assertEquals(line.problem, Line.State.SENT, line.state);
            assertTrue(engine.pcSeen());
            assertEquals(Collections.singletonList("T(刚打开就发)"), vrchat.chatbox(1, 2000));
        } finally {
            engine.unwatch(watcher);
        }
    }

    @Test
    public void somebodyElsesVrchatIsNotTakenUnasked() throws Exception {
        assumeFalse("this machine has no network", Discovery.interfaces().isEmpty());
        engine.store.set("pc.address", "");
        engine.store.set("pc.port", 0);
        engine.store.set("pc.last", "10.255.255.1");
        engine.aim();
        Engine.Watcher watcher = () -> { };
        try (Fakes.Mdns pc = new Fakes.Mdns(vrchat.port(), true)) {
            engine.watch(watcher);
            await(() -> !engine.found.isEmpty() && !engine.searching);
            assertEquals("10.255.255.1", engine.pcAddress());
            assertTrue(engine.choiceNeeded());
            engine.choose(engine.found.get(0));
            assertFalse(engine.choiceNeeded());
            assertTrue(engine.pcSeen());
            submit("换过来了");
            settled();
            assertEquals(Collections.singletonList("T(换过来了)"), vrchat.chatbox(1, 2000));
        } finally {
            engine.unwatch(watcher);
        }
    }

    @Test
    public void theOriginalCanGoAlong() throws Exception {
        engine.store.set("original", 1);
        submit("你好");
        settled();
        assertEquals(Collections.singletonList("你好 (T(你好))"), vrchat.chatbox(1, 2000));
    }

    @Test
    public void linesAndContextSurviveARestart() throws Exception {
        submit("重启前");
        settled();
        engine = restart();
        assertEquals("T(重启前)", engine.lines.get(0).translation);
        submit("重启后");
        settled();
        assertTrue(Fakes.Chat.user(chat.requests.get(1)).startsWith("<context>\n- [self] \"重启前\" => \"T(重启前)\"\n"));
        engine.clear();
        submit("清空后");
        settled();
        assertFalse(Fakes.Chat.user(chat.requests.get(2)).contains("<context>"));
        engine = restart();
        assertEquals(1, engine.lines.size());
    }

    @Test
    public void clearingForgetsALineInTheWorks() throws Exception {
        submit("慢慢来");
        engine.clear();
        submit("新的");
        settled();
        assertEquals(1, engine.lines.size());
        assertEquals(Collections.singletonList("T(新的)"), vrchat.chatbox(1, 2000));
        Thread.sleep(300);
        assertEquals(1, vrchat.chatbox().size());
    }

    @Test
    public void incompleteSettingsAreExplained() throws Exception {
        Store store = engine.store;
        store.setKind(Service.Kind.DEEPSEEK);
        assertEquals("密钥还没填好，请到设置里检查", problem());
        store.set("DEEPSEEK.key", "密 钥");
        assertEquals("密钥里有空格或中文等不能用的字符，请到设置里检查", problem());
        store.setKind(Service.Kind.CUSTOM);
        store.set("CUSTOM.extra", "{oops");
        assertEquals("附加参数不对，请到设置里检查", problem());
        store.set("CUSTOM.extra", "");
        store.set("CUSTOM.model", " ");
        assertEquals("模型还没选好，请到设置里检查", problem());
        store.set("CUSTOM.model", "m");
        store.set("CUSTOM.base", " ");
        assertEquals("接口地址还没填好，请到设置里检查", problem());
        store.set("CUSTOM.base", "not an address");
        assertEquals("接口地址不对，请到设置里检查", problem());
        store.set("CUSTOM.base", "http://api.example.com/v1");
        store.set("CUSTOM.key", "sk-1");
        assertEquals("这个接口地址没有加密，会泄露密钥，要用 https 开头的，请到设置里检查", problem());
        assertEquals(0, chat.requests.size());
    }

    private String problem() throws InterruptedException {
        Line line = submit("你好");
        settled();
        assertEquals(Line.State.UNTRANSLATED, line.state);
        return line.problem;
    }

    @Test
    public void addressesMayBePastedInAnyForm() {
        String path = "/chat/completions";
        assertEquals("https://api.siliconflow.cn/v1", Store.customBase(" api.siliconflow.cn/v1/ ", path));
        assertEquals("https://api.x.cn/v1", Store.customBase("https://api.x.cn/v1/chat/completions", path));
        assertEquals("http://192.168.1.5:11434/v1", Store.customBase("192.168.1.5:11434/v1", path));
        assertEquals("http://localhost:1234/v1", Store.customBase("localhost:1234/v1", path));
    }

    @Test
    public void theLanguageRowRemembersNewOnes() {
        Store store = engine.store;
        store.choose("fr");
        store.choose("ja");
        assertEquals(Arrays.asList("fr", "en", "ja", "ko"), store.chips());
        for (String one : new String[]{"de", "es", "it", "pt"}) store.choose(one);
        assertEquals(Arrays.asList("pt", "it", "es", "de", "fr", "en"), store.chips());
        assertEquals("pt", store.target());
    }
}
