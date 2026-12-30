package app.suishouyi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.os.LocaleList;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAlertDialog;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The app speaks the language of whoever holds the phone. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LanguagesTest {
    private static final String SCREEN = "-w360dp-h720dp-xhdpi";
    /** Names and signs that are the same everywhere. */
    private static final Set<String> SAME = new HashSet<>(Arrays.asList("OK", "PC", "Suishouyi", "DeepSeek", "OpenAI",
            "OpenRouter", "Qwen (Alibaba Cloud)", "%1$s (%2$d)"));

    private final Application app = RuntimeEnvironment.getApplication();
    private Fakes.Chat chat;

    @Before
    public void start() throws Exception {
        chat = new Fakes.Chat((number, request) -> Fakes.Chat.user(request).contains("broken") ? "503 {}"
                : Fakes.Chat.answer("T(" + number + ")"));
    }

    @After
    public void stop() throws Exception {
        chat.close();
    }

    private SharedPreferences saved() {
        return app.getSharedPreferences("app", Context.MODE_PRIVATE);
    }

    @Test
    public void aNewPhoneBeginsWithItsOwnLanguage() {
        String[][] all = {{"en-rUS", "en", "en", "ja", "ja,ko,zh-CN"}, {"ja-rJP", "ja", "ja", "en", "en,ko,zh-CN"},
                {"ko-rKR", "ko", "ko", "en", "en,ja,zh-CN"}, {"zh-rCN", "zh-CN", "zh-CN", "en", "en,ja,ko"},
                {"b+zh+Hans+SG", "zh-CN", "zh-CN", "en", "en,ja,ko"}, {"zh-rTW", "zh-TW", "zh-TW", "en", "en,ja,ko"},
                {"zh-rHK", "zh-TW", "zh-TW", "en", "en,ja,ko"}, {"fr-rCA", "en", "fr", "en", "en,ja,ko,zh-CN"},
                {"in-rID", "en", "id", "en", "en,ja,ko,zh-CN"}, {"nb-rNO", "en", "no", "en", "en,ja,ko,zh-CN"},
                {"sr-rRS", "en", Languages.AUTO, "en", "en,ja,ko,zh-CN"}};
        for (String[] one : all) {
            saved().edit().clear().commit();
            RuntimeEnvironment.setQualifiers(one[0]);
            Store store = new Store(app);
            assertEquals(one[0], one[1], store.texts().getString(R.string.language));
            assertEquals(one[0], one[2], store.source());
            assertEquals(one[0], one[3], store.target());
            assertEquals(one[0], one[4], String.join(",", store.chips()));
            assertEquals("the other keys only work there", !one[2].equals("zh-CN"), store.qwenWorld());
        }
    }

    /** Android speaks the first of the phone's languages that the app knows, but people type the first of all. */
    @Test
    public void whoeverKnowsSeveralLanguagesTypesTheFirst() {
        String[][] all = {{"fr-FR,en-US", "en-rUS", "fr", "en"}, {"id-ID,ja-JP,en-US", "ja-rJP", "id", "ja"},
                {"ko-KR,en-US", "ko-rKR", "ko", "ko"}, {"en-US,zh-CN", "en-rUS", "en", "en"}};
        for (String[] one : all) {
            saved().edit().clear().commit();
            RuntimeEnvironment.setQualifiers(one[1]);
            LocaleList.setDefault(LocaleList.forLanguageTags(one[0]));
            Store store = new Store(app);
            assertEquals(one[0], one[2], store.source());
            assertEquals(one[0], one[3], store.language());
        }
    }

    @Test
    public void whoeverBeganWithChineseKeepsIt() {
        RuntimeEnvironment.setQualifiers("en-rUS");
        saved().edit().putString("lines", "[]").commit();
        Store store = new Store(app);
        assertEquals("zh-CN", store.source());
        assertEquals("en", store.target());
        assertEquals(Arrays.asList("en", "ja", "ko"), store.chips());
        assertFalse(store.qwenWorld());
        store.set("source", "ja");
        store.set("chips", "fr,ja,en");
        store = new Store(app);
        assertEquals("ja", store.source());
        assertEquals("chosen, even if it is the own one", Arrays.asList("fr", "ja", "en"), store.chips());
    }

    /** Every text there is, after its name. */
    private static List<String[]> all(Resources texts) throws Exception {
        List<String[]> all = new ArrayList<>();
        for (Field one : R.string.class.getFields()) {
            all.add(new String[]{one.getName(), texts.getString(one.getInt(null))});
        }
        for (Field one : R.array.class.getFields()) {
            for (String text : texts.getStringArray(one.getInt(null))) all.add(new String[]{one.getName(), text});
        }
        for (Field one : R.plurals.class.getFields()) {
            for (int count : new int[]{1, 2}) {
                all.add(new String[]{one.getName(), texts.getQuantityText(one.getInt(null), count).toString()});
            }
        }
        return all;
    }

    private Resources speaking(String language) {
        return app.createConfigurationContext(Languages.only(language)).getResources();
    }

    @Test
    public void everyTextIsTranslated() throws Exception {
        List<String[]> english = all(speaking("en"));
        assertTrue(english.size() > 150);
        for (String language : Languages.APP) {
            String strange = language.equals("ja") ? ".*\\p{IsHangul}.*"
                    : language.startsWith("zh") ? ".*[\\p{IsHangul}\\p{IsHiragana}\\p{IsKatakana}].*"
                    : language.equals("ko") ? ".*[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}].*"
                    : ".*[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsHangul}].*";
            List<String[]> texts = all(speaking(language));
            assertEquals(english.size(), texts.size());
            for (int i = 0; i < texts.size(); i++) {
                String text = texts.get(i)[1];
                String about = language + " " + texts.get(i)[0] + ": " + text;
                assertFalse(about, text.isEmpty() || text.replace("\n", " ").matches(strange));
                if (!language.equals("en")) {
                    assertTrue(about, !text.equals(english.get(i)[1]) || SAME.contains(text));
                }
            }
            assertTrue("quotes are easily lost on the way here", speaking(language).getString(R.string.extra).contains("{\""));
        }
    }

    @Test
    public void everyProblemIsExplained() {
        for (String language : Languages.APP) {
            Resources texts = speaking(language);
            Set<String> seen = new HashSet<>();
            for (Failure.Why why : Failure.Why.values()) {
                Failure failure = why == Failure.Why.SETUP ? Failure.setup(R.string.setup_no_key) : new Failure(why, 418, "teapot");
                String text = failure.text(texts);
                assertTrue(text, text.length() > 3 && seen.add(text));
                assertEquals(text, why == Failure.Why.BROKEN, text.contains("teapot"));
                assertFalse("something follows: " + text, text.matches(".*[.。]"));
                assertTrue(ServiceEar.explain(failure, texts).contains(text));
                String full = failure.fullText(texts);
                assertTrue(full, full.startsWith(text) && full.contains("418") == (why != Failure.Why.SETUP));
                assertEquals(full, why != Failure.Why.SETUP ? 1 : 0, full.split("teapot", -1).length - 1);
            }
        }
    }

    /** Fails when a text does not have the room it needs. */
    private static void assertNothingCut(View view, String about) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) assertNothingCut(group.getChildAt(i), about);
        }
        if (!(view instanceof TextView) || view instanceof EditText || ((TextView) view).length() == 0) return;
        TextView text = (TextView) view;
        String what = about + ": " + text.getText();
        Layout layout = text.getLayout();
        assertTrue(what, layout.getHeight() <= text.getHeight() - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom());
        for (int i = 0; i < layout.getLineCount(); i++) {
            assertEquals(what, 0, layout.getEllipsisCount(i));
            assertTrue(what, layout.getLineMax(i) <= layout.getWidth() + 1);
        }
        // Words that are cut in the middle look broken, except where languages have no spaces
        for (int i = 1; i < layout.getLineCount(); i++) {
            int at = layout.getLineStart(i);
            boolean inside = isLatin(text.getText().charAt(at - 1)) && isLatin(text.getText().charAt(at));
            assertFalse(what + " at " + at, inside && !text.getText().toString().contains("://"));
        }
    }

    private static boolean isLatin(char c) {
        return c < 0x250 && Character.isLetter(c);
    }

    private void screens(String language, String name) throws Exception {
        saved().edit().clear().commit();
        Engine engine = EngineTest.restart();
        EngineTest.use(engine.store, chat);
        engine.store.set("pc.address", "192.0.2.1");
        engine.aim();
        assertEquals(language, engine.store.texts().getString(R.string.language));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            shadowOf(activity.getMainLooper()).idle();
            assertNothingCut(activity.findViewById(R.id.root), name);
            ScreensTest.picture(activity, name + "-empty");
            engine.submit("fine");
            engine.submit("broken");
            EngineTest.await(() -> engine.lines.stream().noneMatch(line -> line.state == Line.State.WORKING));
            engine.voice.refused();
            shadowOf(activity.getMainLooper()).idle();
            assertNothingCut(activity.findViewById(R.id.root), name);
            ScreensTest.picture(activity, name + "-lines");
        }
        try (ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsActivity activity = controller.get();
            for (Service.Kind kind : Service.Kind.values()) {
                ScreensTest.pick(activity, R.id.service, kind.ordinal());
                assertNothingCut(activity.findViewById(R.id.root), name);
            }
            for (Speech.Kind kind : Speech.Kind.values()) {
                ScreensTest.pick(activity, R.id.speech, kind.ordinal());
                assertNothingCut(activity.findViewById(R.id.root), name);
            }
            View all = ((ScrollView) activity.findViewById(R.id.scroll)).getChildAt(0);
            ScreensTest.picture(all, name + "-settings");
            ScreensTest.pick(activity, R.id.service, Service.Kind.QWEN.ordinal());
            ScreensTest.pick(activity, R.id.speech, Speech.Kind.QWEN.ordinal());
            ScreensTest.picture(all, name + "-settings-qwen");
            for (int row : new int[]{R.id.service, R.id.model, R.id.speech, R.id.app_language, R.id.memory_minutes, R.id.forget}) {
                activity.findViewById(row).performClick();
                shadowOf(activity.getMainLooper()).idle();
                AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
                View shown = dialog.getWindow().getDecorView();
                assertNothingCut(shown, name);
                ScreensTest.picture(shown, name + "-dialog-" + activity.getResources().getResourceEntryName(row));
                dialog.dismiss();
            }
        }
    }

    @Test
    public void bothScreensFitInEnglish() throws Exception {
        RuntimeEnvironment.setQualifiers("en-rUS" + SCREEN);
        screens("en", "en");
    }

    @Test
    public void bothScreensFitInJapanese() throws Exception {
        RuntimeEnvironment.setQualifiers("ja-rJP" + SCREEN);
        screens("ja", "ja");
    }

    @Test
    public void bothScreensFitInKorean() throws Exception {
        RuntimeEnvironment.setQualifiers("ko-rKR" + SCREEN);
        screens("ko", "ko");
    }

    @Test
    public void bothScreensFitInChinese() throws Exception {
        RuntimeEnvironment.setQualifiers("zh-rCN" + SCREEN);
        screens("zh-CN", "zh-CN");
    }

    @Test
    public void bothScreensFitInTraditionalChinese() throws Exception {
        RuntimeEnvironment.setQualifiers("zh-rHK" + SCREEN);
        screens("zh-TW", "zh-TW");
    }

    /** Also where people write from right to left and have digits of their own. */
    @Test
    public void allOtherPhonesGetProperEnglish() throws Exception {
        RuntimeEnvironment.setQualifiers("ar-rEG-ldrtl" + SCREEN);
        screens("en", "ar");
        try (ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            Activity settings = controller.get();
            assertEquals(View.LAYOUT_DIRECTION_LTR, settings.findViewById(R.id.root).getLayoutDirection());
            assertEquals("Lines to remember\nThe last 8 lines",
                    ((TextView) settings.findViewById(R.id.memory_lines)).getText().toString());
        }
        assertEquals("error 3", Engine.of(app).store.texts().getString(R.string.ear_error, 3));
    }

    @Test
    public void largeTextFitsInEveryLanguage() throws Exception {
        for (String language : Languages.APP) {
            RuntimeEnvironment.setQualifiers(language.replace("-", "-r") + SCREEN);
            RuntimeEnvironment.setFontScale(1.3f);
            screens(language, language + "-large");
        }
    }

    @Test
    public void anotherLanguageCanBeChosen() throws Exception {
        RuntimeEnvironment.setQualifiers("en-rUS" + SCREEN);
        Engine engine = EngineTest.restart();
        EngineTest.use(engine.store, chat);
        try (ActivityController<MainActivity> main = Robolectric.buildActivity(MainActivity.class).setup()) {
            assertEquals("Japanese", ScreensTest.chip(main.get(), "ja").getText().toString());
            main.pause().stop();
            try (ActivityController<SettingsActivity> settings = Robolectric.buildActivity(SettingsActivity.class).setup()) {
                assertEquals("App language\nSame as the phone", appLanguage(settings.get()));
                settings.get().findViewById(R.id.app_language).performClick();
                AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
                List<String> rows = new ArrayList<>();
                for (int i = 0; i < dialog.getListView().getCount(); i++) {
                    rows.add(dialog.getListView().getItemAtPosition(i).toString());
                }
                assertEquals(Arrays.asList("Same as the phone", "English", "简体中文", "繁體中文", "日本語", "한국어"), rows);
                assertEquals(0, dialog.getListView().getCheckedItemPosition());
                dialog.dismiss();
                choose(settings, 4);
                assertEquals("アプリの表示言語（Language）\n日本語", appLanguage(settings.get()));
                assertEquals("what is typed has nothing to do with it", "en", engine.store.source());
            }
            main.restart().start().resume().visible();
            EngineTest.await(() -> ScreensTest.chip(main.get(), "ko").getText().toString().equals("韓国語"));
            engine.store.set("CUSTOM.model", "");
            engine.submit("hi");
            EngineTest.await(() -> engine.lines.get(0).state == Line.State.UNTRANSLATED);
            assertEquals("モデルが選ばれていません。設定を確認してください", engine.lines.get(0).problem);
            try (ActivityController<SettingsActivity> settings = Robolectric.buildActivity(SettingsActivity.class).setup()) {
                choose(settings, 0);
                assertEquals("App language\nSame as the phone", appLanguage(settings.get()));
            }
        }
    }

    private static void choose(ActivityController<SettingsActivity> settings, int index) throws Exception {
        Activity before = settings.get();
        ScreensTest.pick(before, R.id.app_language, index);
        EngineTest.await(() -> settings.get() != before);
    }

    private static String appLanguage(Activity settings) {
        return ((TextView) settings.findViewById(R.id.app_language)).getText().toString();
    }

    /** What the user tries out is in their own language, and never translated into the same. */
    @Test
    public void theTestSpeaksTheirLanguage() throws Exception {
        String[][] all = {{"en-rUS", "ja", "Hi, how was your day?", "en", "ja"}, {"en-rUS", "en", "Hi, how was your day?", "en", "ja"},
                {"ko-rKR", "zh-CN", "안녕, 오늘 하루 어땠어?", "ko", "zh-CN"}, {"ja-rJP", "ja", "こんにちは、今日はどんな一日だった？", "ja", "en"},
                {"zh-rCN", "", "你好，今天过得怎么样？", "zh-CN", "en"}};
        for (String[] one : all) {
            saved().edit().clear().commit();
            RuntimeEnvironment.setQualifiers(one[0]);
            Engine engine = EngineTest.restart();
            EngineTest.use(engine.store, chat);
            engine.store.set("target", one[1]);
            chat.requests.clear();
            List<String> results = new ArrayList<>();
            engine.test((result, good) -> results.add(good + result));
            EngineTest.await(() -> !results.isEmpty());
            assertTrue(results.get(0), results.get(0).startsWith("true") && results.get(0).contains("T("));
            Object request = chat.requests.get(0);
            assertTrue(Fakes.Chat.user(request).contains(one[2]));
            assertEquals(Prompt.system(false, one[3], one[4]),
                    Json.get(Json.array(Json.get(request, "messages")).get(0), "content"));
        }
    }
}
