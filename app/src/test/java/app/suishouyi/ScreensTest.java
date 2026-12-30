package app.suishouyi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAlertDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Both screens on the framework itself. Leaves pictures of them in build/screens. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w392dp-h720dp-xhdpi")
public class ScreensTest {
    private Fakes.Vrchat vrchat;
    private Fakes.Chat chat;
    private Engine engine;
    /** What the service says when it is asked for its models. */
    private volatile String models = "404 {}";

    @Before
    public void start() throws Exception {
        vrchat = new Fakes.Vrchat();
        chat = new Fakes.Chat((number, request) -> {
            if (request.equals("GET /v1/models")) return models;
            String text = Fakes.Chat.user(request);
            text = text.substring(text.lastIndexOf("<input>"));
            if (text.contains("卡")) return "503 {}";
            return Fakes.Chat.answer(text.contains("模型") ? "Hahaha, this avatar of yours is just so adorable! Where did you get it?"
                    : "ちょっとご飯食べてくるね。後で戻ってきてみんなと遊ぼう！");
        });
        engine = EngineTest.restart();
        EngineTest.use(engine.store, chat);
        engine.store.set("pc.address", "127.0.0.1");
        engine.store.set("pc.port", vrchat.port());
        engine.aim();
    }

    @After
    public void stop() throws Exception {
        vrchat.close();
        chat.close();
    }

    static void picture(Activity activity, String name) throws Exception {
        picture(activity.getWindow().getDecorView(), name);
    }

    static void picture(View root, String name) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(root.getContext().getColor(R.color.ground));
        root.draw(new Canvas(bitmap));
        File file = new File("build/screens/" + RuntimeEnvironment.getApiLevel() + "-" + name + ".png");
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private void type(Activity activity, String text) throws Exception {
        int before = engine.lines.size();
        EditText input = activity.findViewById(R.id.input);
        input.setText(text);
        input.onEditorAction(EditorInfo.IME_ACTION_SEND);
        assertEquals("", input.getText().toString());
        assertEquals(before + 1, engine.lines.size());
        EngineTest.await(() -> engine.lines.get(before).state != Line.State.WORKING);
    }

    /** The chip of a language. What it is called depends on the version of Android as well. */
    static TextView chip(Activity activity, String language) {
        String text = Languages.shown(language, activity.getResources());
        ViewGroup row = activity.findViewById(R.id.languages);
        for (int i = 0; i < row.getChildCount(); i++) {
            TextView chip = (TextView) row.getChildAt(i);
            if (chip.getText().toString().equals(text)) return chip;
        }
        throw new AssertionError(text);
    }

    private static View row(Activity activity, int position) {
        ListView list = activity.findViewById(R.id.lines);
        return list.getChildAt(position - list.getFirstVisiblePosition());
    }

    private void conversation(Activity activity) throws Exception {
        type(activity, "哈哈哈你这个模型也太可爱了吧！在哪买的？");
        chip(activity, "ja").performClick();
        type(activity, "我先去吃个饭，等会儿回来找你们玩");
        chip(activity, Languages.ORIGINAL).performClick();
        type(activity, "晚点见～");
        chip(activity, "ko").performClick();
        type(activity, "刚刚卡了一下");
        EngineTest.await(() -> true);
    }

    @Test
    public void typingWorksFromTheFirstMoment() throws Exception {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            assertTrue(activity.findViewById(R.id.input).hasFocus());
            assertEquals(View.VISIBLE, activity.findViewById(R.id.empty).getVisibility());
            assertTrue(chip(activity, "en").isSelected());
            picture(activity, "empty");

            conversation(activity);
            assertEquals(View.GONE, activity.findViewById(R.id.empty).getVisibility());
            assertEquals(3, vrchat.chatbox(3, 2000).size());
            assertEquals("晚点见～", vrchat.chatbox().get(2));
            View failed = row(activity, 3);
            assertEquals("服务暂时出错", ((TextView) failed.findViewById(R.id.state)).getText().toString());
            picture(activity, "conversation");

            failed.findViewById(R.id.original).performClick();
            EngineTest.await(() -> engine.lines.get(3).state == Line.State.SENT);
            assertEquals("刚刚卡了一下", vrchat.chatbox(4, 2000).get(3));

            // Blank input stays where it is
            ((EditText) activity.findViewById(R.id.input)).setText("  ");
            activity.findViewById(R.id.send).performClick();
            assertEquals(4, engine.lines.size());

            controller.recreate();
            EngineTest.await(() -> ((ListView) controller.get().findViewById(R.id.lines)).getChildCount() > 0);
            assertEquals(4, ((ListView) controller.get().findViewById(R.id.lines)).getCount());
        }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h640dp-night-xhdpi", fontScale = 1.5f)
    public void darkAndLargeText() throws Exception {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            conversation(controller.get());
            picture(controller.get(), "dark-large");
        }
        try (ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            picture(controller.get(), "settings-dark-large");
            models = "200 " + ModelsTest.list(ModelsTest.MIXED);
            AlertDialog dialog = opened(R.id.model, controller.get());
            picture(dialog.getWindow().getDecorView(), "model-dark-large");
        }
        try (ActivityController<SettingsActivity> controller = speechSettings()) {
            picture(controller.get(), "settings-speech-dark-large");
        }
    }

    private static ActivityController<SettingsActivity> speechSettings() {
        Intent there = new Intent().putExtra(SettingsActivity.HEADING, R.id.speech_heading);
        ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class, there).setup();
        shadowOf(controller.get().getMainLooper()).idle();
        return controller;
    }

    @Test
    public void speechIsSetUp() throws Exception {
        Store store = engine.store;
        store.setKind(Service.Kind.QWEN);
        try (ActivityController<SettingsActivity> controller = speechSettings()) {
            SettingsActivity activity = controller.get();
            TextView chosen = activity.findViewById(R.id.speech);
            TextView note = activity.findViewById(R.id.speech_note);
            EditText key = activity.findViewById(R.id.speech_key);
            View region = activity.findViewById(R.id.speech_region);
            TextView model = activity.findViewById(R.id.speech_model);
            assertEquals("当前服务\n手机自带（不用密钥）", chosen.getText().toString());
            assertEquals("这部手机没有开放自带的语音识别，请在上面换一个。", note.getText().toString());
            assertFalse(key.isShown());

            EditText translating = activity.findViewById(R.id.key);
            translating.setText("sk-qwen");
            assertEquals("taken without being asked", "当前服务\n通义千问（阿里云百炼）", chosen.getText().toString());
            assertEquals("和翻译用同一个密钥，按用量付费。", note.getText().toString());
            assertFalse(key.isShown() || region.isShown() || model.isShown());
            assertEquals("sk-qwen", store.speech().key);

            pick(activity, R.id.speech, Speech.Kind.SILICONFLOW.ordinal());
            assertTrue(key.isShown());
            assertEquals("", key.getText().toString());
            key.setText("sk-silicon");
            assertEquals("sk-silicon", store.speech().key);
            assertEquals("sk-qwen", translating.getText().toString());
            picture(activity, "settings-speech");

            pick(activity, R.id.service, Service.Kind.DEEPSEEK.ordinal());
            assertEquals("stays as chosen", Speech.Kind.SILICONFLOW, store.speechKind());
            ((EditText) activity.findViewById(R.id.key)).setText("sk-deepseek");
            pick(activity, R.id.speech, Speech.Kind.DEEPSEEK.ordinal());
            assertEquals("当前服务\nDeepSeek", chosen.getText().toString());
            assertFalse(key.isShown() || region.isShown() || model.isShown());
            assertEquals("sk-deepseek", store.speech().key);
            picture(activity, "settings-speech-deepseek");
            pick(activity, R.id.service, Service.Kind.INDEX.ordinal());
            assertTrue(key.isShown());
            String[] marks = {"没有开放", "platform.deepseek.com", "阿里云百炼", "platform.openai.com", "openrouter.ai",
                    "cloud.siliconflow.cn", "/audio/transcriptions"};
            assertEquals(marks.length, Speech.Kind.values().length);
            for (int i = 0; i < marks.length; i++) {
                pick(activity, R.id.speech, i);
                assertTrue(note.getText().toString(), note.getText().toString().contains(marks[i]));
            }
            pick(activity, R.id.speech, Speech.Kind.QWEN.ordinal());
            assertEquals("sk-qwen", key.getText().toString());
            assertTrue(region.isShown());
            pick(activity, R.id.speech_region, 1);
            assertTrue(store.qwenWorld());
            assertEquals("账号地区\n国际站（新加坡）", ((TextView) region).getText().toString());

            pick(activity, R.id.speech, Speech.Kind.CUSTOM.ordinal());
            assertEquals("模型\n没选，自己电脑上的服务可以不选", model.getText().toString());
            model.performClick();
            assertEquals("接口地址还没填好", message());
            EditText base = activity.findViewById(R.id.speech_base);
            // The way to the models has to be completed like the way to the recognition
            base.setText(chat.base().replace("http://", "").replace("/v1", ""));
            key.setText("sk-groq");
            models = "200 " + ModelsTest.list("llama-3.1-8b-instant", "whisper-large-v3", "whisper-large-v3-turbo");
            AlertDialog dialog = opened(R.id.speech_model, activity);
            assertEquals(Arrays.asList("whisper-large-v3", "whisper-large-v3-turbo", "llama-3.1-8b-instant"), rows(dialog));
            choose(dialog, 1);
            assertEquals("模型\nwhisper-large-v3-turbo", model.getText().toString());
            assertTrue(chat.headers.get(0).contains("\r\nAuthorization: Bearer sk-groq\r\n"));
            base.setText("api.groq.com/openai/v1");
            assertEquals("https://api.groq.com/openai/v1/audio/transcriptions", store.speech().url);
            assertEquals("whisper-large-v3-turbo", store.speech().model);
            picture(activity, "settings-speech-custom");
        }
    }

    @Test
    public void anotherLanguageJoinsTheRow() throws Exception {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            ViewGroup row = controller.get().findViewById(R.id.languages);
            TextView more = (TextView) row.getChildAt(row.getChildCount() - 1);
            assertEquals("更多…", more.getText().toString());
            more.performClick();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(dialog);
            assertEquals(35, dialog.getListView().getCount());
            int french = Ui.indexOf("fr");
            dialog.getListView().performItemClick(null, french, french);
            EngineTest.await(() -> true);
            assertEquals("fr", engine.store.target());
            assertTrue(chip(controller.get(), "fr").isSelected());
        }
    }

    @Test
    public void theStatusTellsWhereLinesGo() throws Exception {
        engine.store.set("pc.address", "");
        try (Fakes.Network quiet = new Fakes.Network();
                ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            TextView status = activity.findViewById(R.id.status);
            assertEquals("正在找电脑上的 VRChat…", status.getText().toString());
            EngineTest.await(() -> engine.missed);
            assertEquals("没找到电脑，点这里看怎么办", status.getText().toString());
            status.performClick();
            Intent help = shadowOf(activity).getNextStartedActivity();
            try (ActivityController<SettingsActivity> opened = Robolectric.buildActivity(SettingsActivity.class, help).setup()) {
                shadowOf(activity.getMainLooper()).idle();
                View scroll = opened.get().findViewById(R.id.scroll);
                assertTrue(scroll.getScrollY() > 0);
                assertEquals(opened.get().findViewById(R.id.pc_heading).getTop(), scroll.getScrollY());
                picture(opened.get(), "settings-pc");
            }
            engine.found.add(new Discovery.Found("192.168.1.5", 9000));
            engine.found.add(new Discovery.Found("192.168.1.6", 9000));
            activity.changed();
            assertEquals("找到 2 台电脑，点这里选一台", status.getText().toString());
            status.performClick();
            ShadowAlertDialog.getLatestAlertDialog().getListView().performItemClick(null, 1, 1);
            EngineTest.await(() -> true);
            assertEquals("VRChat 在 192.168.1.6", status.getText().toString());
            engine.found.clear();
            engine.found.add(new Discovery.Found("192.168.1.7", 9000));
            activity.changed();
            assertEquals("VRChat 在另一台电脑 192.168.1.7，点这里换", status.getText().toString());
            engine.found.clear();
            engine.missed = false;
            activity.changed();
            assertEquals("发往 192.168.1.6", status.getText().toString());
            engine.missed = true;
            activity.changed();
            assertEquals("发往 192.168.1.6，没查到 VRChat", status.getText().toString());
        }
    }

    @Test
    public void aServiceIsSetUpAndTested() throws Exception {
        engine.store.setKind(Service.Kind.INDEX);
        try (ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsActivity activity = controller.get();
            assertEquals(View.GONE, activity.findViewById(R.id.key_part).getVisibility());
            picture(activity, "settings-free");

            pick(activity, R.id.service, Service.Kind.DEEPSEEK.ordinal());
            EditText key = activity.findViewById(R.id.key);
            assertTrue(key.isShown());
            key.setText(" sk-deepseek \n");
            picture(activity, "settings-key");
            assertEquals("sk-deepseek", engine.store.service().key);
            assertEquals(Service.DEEPSEEK_MODEL, engine.store.service().model);

            pick(activity, R.id.service, Service.Kind.OPENROUTER.ordinal());
            assertEquals("each service has its own key", "", key.getText().toString());
            key.setText("sk-or");
            pick(activity, R.id.model, 2);
            assertTrue(engine.store.service().luna());

            pick(activity, R.id.service, Service.Kind.QWEN.ordinal());
            key.setText("sk-qwen");
            assertEquals(Service.QWEN_CHINA, engine.store.service().base);
            pick(activity, R.id.region, 1);
            assertEquals(Service.QWEN_WORLD, engine.store.service().base);

            pick(activity, R.id.service, Service.Kind.CUSTOM.ordinal());
            assertEquals(chat.base(), ((EditText) activity.findViewById(R.id.base)).getText().toString());
            picture(activity, "settings-custom");
            activity.findViewById(R.id.test).performClick();
            TextView result = activity.findViewById(R.id.test_result);
            EngineTest.await(() -> result.getText().toString().startsWith("成功"));
            assertEquals("a test is not part of the conversation", 0, engine.lines.size());

            pick(activity, R.id.service, Service.Kind.DEEPSEEK.ordinal());
            assertEquals(" sk-deepseek \n", key.getText().toString());
            assertFalse(result.isShown());

            activity.findViewById(R.id.test_chatbox).performClick();
            assertEquals("随手译：能看到这句，就说明连上了", vrchat.chatbox(1, 2000).get(0));
        }
    }

    @Test
    public void modelsAreChosenInsteadOfTyped() throws Exception {
        Store store = engine.store;
        store.setKind(Service.Kind.DEEPSEEK);
        try (ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsActivity activity = controller.get();
            TextView model = activity.findViewById(R.id.model);
            assertEquals("模型\nDeepSeek V4.1 Flash（推荐）", model.getText().toString());
            model.performClick();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertEquals(Arrays.asList("DeepSeek V4.1 Flash（推荐）", "DeepSeek V4 Pro（更贵）", "更多…"), rows(dialog));
            assertEquals(0, dialog.getListView().getCheckedItemPosition());
            shadowOf(activity.getMainLooper()).idle();
            picture(dialog.getWindow().getDecorView(), "model-choice");
            choose(dialog, 1);
            assertEquals("模型\nDeepSeek V4 Pro（更贵）", model.getText().toString());
            assertEquals("deepseek-v4-pro", store.model(Service.Kind.DEEPSEEK));
            picture(activity, "settings-model");
            pick(activity, R.id.model, 0);
            assertEquals("the next version may prefer another", "", store.get("DEEPSEEK.model", "?"));
            assertEquals("deepseek-flash", store.model(Service.Kind.DEEPSEEK));

            pick(activity, R.id.model, 2);
            assertEquals("密钥还没填好", message());

            // Typed in version 1.1
            store.set("QWEN.model", " qwen3.6-plus ");
            pick(activity, R.id.service, Service.Kind.QWEN.ordinal());
            assertEquals("模型\nqwen3.6-plus", model.getText().toString());
            model.performClick();
            dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertEquals(Arrays.asList("Qwen3.8 Flash（推荐）", "Qwen3.7 Plus（更贵）", "Qwen4 Max（最贵）", "qwen3.6-plus", "更多…"),
                    rows(dialog));
            assertEquals(3, dialog.getListView().getCheckedItemPosition());
            choose(dialog, 2);
            assertEquals("qwen4-max", store.model(Service.Kind.QWEN));

            pick(activity, R.id.service, Service.Kind.OPENROUTER.ordinal());
            model.performClick();
            assertEquals("ready-made ones only", Arrays.asList("Gemma 4", "DeepSeek V4.1 Flash", "GPT-6 Luna"),
                    rows(ShadowAlertDialog.getLatestAlertDialog()));
        }
        assertEquals(0, chat.requests.size());
    }

    @Test
    public void aServiceTellsItsModels() throws Exception {
        String[] names = new String[40];
        for (int i = 0; i < names.length; i++) names[i] = "maker/Model-" + (char) ('A' + i % 26) + "-" + i;
        names[7] = "deepseek-ai/DeepSeek-V4.1-Flash";
        names[9] = "Pro/deepseek-ai/DeepSeek-V3.2";
        models = "200 " + ModelsTest.list(names);
        engine.store.set("CUSTOM.model", "");
        try (ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsActivity activity = controller.get();
            TextView model = activity.findViewById(R.id.model);
            assertEquals("模型\n没选，点这里选", model.getText().toString());
            AlertDialog dialog = opened(R.id.model, activity);
            ListView list = dialog.findViewById(R.id.models);
            assertEquals(40, list.getCount());
            EditText search = dialog.findViewById(R.id.search);
            assertFalse("no keyboard before it is needed", search.hasFocus());
            assertAboveKeyboard(dialog);
            picture(dialog.getWindow().getDecorView(), "model-search");
            search.setText("flash DEEP ");
            assertEquals(Collections.singletonList("deepseek-ai/DeepSeek-V4.1-Flash"), rows(list));
            search.setText("no such thing");
            shadowOf(activity.getMainLooper()).idle();
            assertEquals(View.VISIBLE, dialog.findViewById(R.id.none).getVisibility());
            search.setText("deepseek");
            shadowOf(activity.getMainLooper()).idle();
            assertEquals(View.GONE, dialog.findViewById(R.id.none).getVisibility());
            assertEquals(Arrays.asList("deepseek-ai/DeepSeek-V4.1-Flash", "Pro/deepseek-ai/DeepSeek-V3.2"), rows(list));
            picture(dialog.getWindow().getDecorView(), "model-found");
            list.performItemClick(null, 1, 1);
            shadowOf(activity.getMainLooper()).idle();
            assertFalse(dialog.isShowing());
            assertEquals("模型\nPro/deepseek-ai/DeepSeek-V3.2", model.getText().toString());
            assertEquals("Pro/deepseek-ai/DeepSeek-V3.2", engine.store.service().model);

            list = opened(R.id.model, activity).findViewById(R.id.models);
            assertEquals("Pro/deepseek-ai/DeepSeek-V3.2", list.getItemAtPosition(list.getCheckedItemPosition()));
        }
    }

    @Test
    public void withoutAListAModelIsTyped() throws Exception {
        try (ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsActivity activity = controller.get();
            AlertDialog dialog = opened(R.id.model, activity);
            assertEquals("这个地址没有模型列表。请检查接口地址，或者自己填模型名。", message());
            picture(dialog.getWindow().getDecorView(), "model-none");
            dialog.getButton(Dialog.BUTTON_NEUTRAL).performClick();
            shadowOf(activity.getMainLooper()).idle();
            dialog = ShadowAlertDialog.getLatestAlertDialog();
            EditText name = dialog.findViewById(R.id.name);
            assertEquals("model", name.getText().toString());
            name.setText(" qwen3:8b ");
            picture(dialog.getWindow().getDecorView(), "model-name");
            dialog.getButton(Dialog.BUTTON_POSITIVE).performClick();
            shadowOf(activity.getMainLooper()).idle();
            assertEquals("qwen3:8b", engine.store.service().model);
            assertEquals("模型\nqwen3:8b", ((TextView) activity.findViewById(R.id.model)).getText().toString());
        }
    }

    @Test
    public void nobodyHasToWaitForTheList() throws Exception {
        try (ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsActivity activity = controller.get();
            activity.findViewById(R.id.model).performClick();
            AlertDialog waiting = ShadowAlertDialog.getLatestAlertDialog();
            assertEquals("正在读取模型列表…", message());
            waiting.getButton(Dialog.BUTTON_NEGATIVE).performClick();
            EngineTest.await(() -> chat.requests.size() == 1);
            Thread.sleep(200);
            shadowOf(activity.getMainLooper()).idle();
            assertEquals(waiting, ShadowAlertDialog.getLatestAlertDialog());

            activity.findViewById(R.id.model).performClick();
            controller.recreate();
            EngineTest.await(() -> chat.requests.size() == 2);
            Thread.sleep(200);
            shadowOf(activity.getMainLooper()).idle();
            assertEquals("正在读取模型列表…", message());
        }
    }

    private static String message() {
        return shadowOf(ShadowAlertDialog.getLatestAlertDialog()).getMessage().toString();
    }

    /** What follows once the service has answered. */
    private static AlertDialog opened(int row, Activity activity) throws Exception {
        activity.findViewById(row).performClick();
        AlertDialog waiting = ShadowAlertDialog.getLatestAlertDialog();
        EngineTest.await(() -> ShadowAlertDialog.getLatestAlertDialog() != waiting);
        shadowOf(activity.getMainLooper()).idle();
        assertFalse(waiting.isShowing());
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    /** Lets a keyboard cover the lower half: the list ends above the buttons and those above the keyboard. */
    private static void assertAboveKeyboard(AlertDialog dialog) throws Exception {
        // Older versions make the whole dialog smaller
        if (RuntimeEnvironment.getApiLevel() < Build.VERSION_CODES.R) return;
        View whole = dialog.getWindow().getDecorView();
        View list = dialog.findViewById(R.id.models);
        View button = dialog.getButton(Dialog.BUTTON_NEGATIVE);
        int[] before = {bottom(list), bottom(button)};
        int keyboard = whole.getHeight() / 2;
        keyboard(whole, keyboard);
        picture(whole, "model-keyboard");
        assertEquals(before[0] - keyboard, bottom(list));
        assertEquals(before[1] - keyboard, bottom(button));
        assertTrue(list.getHeight() > 0);
        keyboard(whole, 0);
        assertEquals(before[0], bottom(list));
        assertEquals(before[1], bottom(button));
    }

    private static void keyboard(View whole, int height) {
        whole.dispatchApplyWindowInsets(new WindowInsets.Builder()
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, height)).build());
        shadowOf(whole.getContext().getMainLooper()).idle();
    }

    private static int bottom(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return at[1] + view.getHeight();
    }

    private static List<String> rows(AlertDialog dialog) {
        return rows(dialog.getListView());
    }

    private static List<String> rows(ListView list) {
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < list.getCount(); i++) rows.add(list.getItemAtPosition(i).toString());
        return rows;
    }

    private static void choose(AlertDialog dialog, int index) {
        dialog.getListView().performItemClick(null, index, index);
        shadowOf(dialog.getContext().getMainLooper()).idle();
    }

    static void pick(Activity activity, int row, int index) {
        activity.findViewById(row).performClick();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        dialog.getListView().performItemClick(null, index, index);
        shadowOf(activity.getMainLooper()).idle();
    }
}
