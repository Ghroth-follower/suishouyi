package app.suishouyi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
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

/** Both screens on the framework itself. Leaves pictures of them in build/screens. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w392dp-h720dp-xhdpi")
public class ScreensTest {
    private Fakes.Vrchat vrchat;
    private Fakes.Chat chat;
    private Engine engine;

    @Before
    public void start() throws Exception {
        vrchat = new Fakes.Vrchat();
        chat = new Fakes.Chat((number, request) -> {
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
        View root = activity.getWindow().getDecorView();
        Bitmap bitmap = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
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

    private static TextView chip(Activity activity, String text) {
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
        chip(activity, "日语").performClick();
        type(activity, "我先去吃个饭，等会儿回来找你们玩");
        chip(activity, "原文").performClick();
        type(activity, "晚点见～");
        chip(activity, "韩语").performClick();
        type(activity, "刚刚卡了一下");
        EngineTest.await(() -> true);
    }

    @Test
    public void typingWorksFromTheFirstMoment() throws Exception {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            assertTrue(activity.findViewById(R.id.input).hasFocus());
            assertEquals(View.VISIBLE, activity.findViewById(R.id.empty).getVisibility());
            assertTrue(chip(activity, "英语").isSelected());
            picture(activity, "empty");

            conversation(activity);
            assertEquals(View.GONE, activity.findViewById(R.id.empty).getVisibility());
            assertEquals(3, vrchat.chatbox(3, 2000).size());
            assertEquals("晚点见～", vrchat.chatbox().get(2));
            View failed = row(activity, 3);
            assertEquals("翻译服务暂时出错", ((TextView) failed.findViewById(R.id.state)).getText().toString());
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
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi", fontScale = 1.5f)
    public void darkAndLargeText() throws Exception {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            conversation(controller.get());
            picture(controller.get(), "dark-large");
        }
        try (ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            picture(controller.get(), "settings-dark-large");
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
            EditText model = activity.findViewById(R.id.speech_model);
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
            pick(activity, R.id.speech, Speech.Kind.QWEN.ordinal());
            assertEquals("sk-qwen", key.getText().toString());
            assertTrue(region.isShown());
            pick(activity, R.id.speech_region, 1);
            assertTrue(store.qwenWorld());
            assertEquals("账号地区\n国际站（新加坡）", ((TextView) region).getText().toString());

            pick(activity, R.id.speech, Speech.Kind.CUSTOM.ordinal());
            ((EditText) activity.findViewById(R.id.speech_base)).setText("api.groq.com/openai/v1");
            key.setText("sk-groq");
            model.setText("whisper-large-v3-turbo");
            assertEquals("https://api.groq.com/openai/v1/audio/transcriptions", store.speech().url);
            assertEquals("whisper-large-v3-turbo", store.speech().model);
            picture(activity, "settings-speech-custom");
        }
    }

    @Test
    public void anotherLanguageJoinsTheRow() throws Exception {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            chip(controller.get(), "更多…").performClick();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(dialog);
            assertEquals(35, dialog.getListView().getCount());
            int french = Ui.indexOf("fr");
            dialog.getListView().performItemClick(null, french, french);
            EngineTest.await(() -> true);
            assertEquals("fr", engine.store.target());
            assertTrue(chip(controller.get(), "法语").isSelected());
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
            pick(activity, R.id.variant, 2);
            assertTrue(engine.store.service().luna());

            pick(activity, R.id.service, Service.Kind.QWEN.ordinal());
            key.setText("sk-qwen");
            assertEquals(Service.QWEN_CHINA, engine.store.service().base);
            pick(activity, R.id.variant, 1);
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

    private static void pick(Activity activity, int row, int index) {
        activity.findViewById(row).performClick();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        dialog.getListView().performItemClick(null, index, index);
        shadowOf(activity.getMainLooper()).idle();
    }
}
