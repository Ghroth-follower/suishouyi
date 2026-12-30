package app.suishouyi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognitionService;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.View;
import android.widget.EditText;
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
import org.robolectric.shadows.ShadowAudioRecord;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowSpeechRecognizer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** From the tap on the microphone to the words in the field, or in VRChat. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w392dp-h720dp-xhdpi")
public class VoiceTest {
    private Fakes.Vrchat vrchat;
    private Fakes.Chat service;
    private Fakes.Microphone microphone;
    private Engine engine;
    private Voice voice;
    private ActivityController<MainActivity> controller;
    /** What came for recognition, and what is answered in turn. The last answer stays. */
    private final List<String> uploads = Collections.synchronizedList(new ArrayList<>());
    private volatile List<String> answers = Collections.singletonList("200 {\"text\":\"这张地图真好看\"}");
    private volatile long answerAfter;

    @Before
    public void start() throws Exception {
        vrchat = new Fakes.Vrchat();
        service = new Fakes.Chat((number, request) -> {
            if (!(request instanceof String)) {
                String text = Fakes.Chat.user(request);
                return Fakes.Chat.answer("T(" + text.substring(text.lastIndexOf("<input>\n") + 8, text.lastIndexOf("\n</input>")) + ")");
            }
            uploads.add((String) request);
            Thread.sleep(answerAfter);
            return answers.get(Math.min(uploads.size(), answers.size()) - 1);
        });
        microphone = new Fakes.Microphone();
        ShadowAudioRecord.setSource(microphone);
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO);
        engine = EngineTest.restart();
        voice = engine.voice;
        EngineTest.use(engine.store, service);
        engine.store.setSpeechKind(Speech.Kind.CUSTOM);
        engine.store.set("SPEECH.base", service.base());
        engine.store.set("SPEECH.model", "whisper");
        engine.store.set("pc.address", "127.0.0.1");
        engine.store.set("pc.port", vrchat.port());
        engine.aim();
        controller = Robolectric.buildActivity(MainActivity.class).setup();
    }

    @After
    public void stop() throws Exception {
        controller.close();
        ShadowAudioRecord.clearSource();
        vrchat.close();
        service.close();
    }

    private <T extends View> T view(int id) {
        return controller.get().findViewById(id);
    }

    private String field() {
        return ((EditText) view(R.id.input)).getText().toString();
    }

    private void type(String text) {
        EditText input = view(R.id.input);
        input.setText(text);
        input.setSelection(text.length());
    }

    /** What the bar says, or null without one. */
    private String bar() {
        TextView bar = view(R.id.voice);
        return bar.getVisibility() == View.VISIBLE ? bar.getText().toString() : null;
    }

    private void tap(int id) {
        view(id).performClick();
        shadowOf(controller.get().getMainLooper()).idle();
    }

    /** Taps the microphone and says something. */
    private void speak() throws Exception {
        int before = microphone.recorded;
        tap(R.id.mic);
        assertEquals(Voice.State.LISTENING, voice.state);
        EngineTest.await(() -> microphone.recorded - before > 2 * Recording.SECOND);
    }

    private void idle() throws Exception {
        EngineTest.await(() -> !voice.busy());
    }

    @Test
    public void wordsWaitInTheFieldUntilTheyAreSent() throws Exception {
        type("我觉得，说实话");
        ((EditText) view(R.id.input)).setSelection(4);
        assertNull(bar());
        shadowOf(controller.get().getMainLooper()).idleFor(Duration.ofSeconds(2));
        speak();
        assertEquals("正在听…点发送直接发出，点方块先看文字", bar());
        EngineTest.await(() -> view(R.id.voice).getBackground().getLevel() > 3000);
        ScreensTest.picture(controller.get(), "listening");
        answerAfter = 500;
        tap(R.id.mic);
        assertEquals("正在识别…", bar());
        idle();
        assertEquals("我觉得，这张地图真好看说实话", field());
        assertNull(bar());
        assertTrue(engine.lines.isEmpty());

        String upload = uploads.get(0);
        assertTrue(upload, upload.contains("name=\"model\"\r\n\r\nwhisper\r\n"));
        assertTrue(upload, upload.contains("name=\"language\"\r\n\r\nzh\r\n"));
        int sound = upload.lastIndexOf("\r\n--") - upload.indexOf("RIFF") - 44;
        assertTrue("ends soon after the tap: " + sound + " of " + microphone.recorded,
                sound > 2 * Recording.SECOND && sound == microphone.recorded);
        assertTrue(vrchat.heard.toString(), vrchat.heard.contains("/chatbox/typing true"));

        tap(R.id.send);
        assertEquals("", field());
        assertEquals(Collections.singletonList("T(我觉得，这张地图真好看说实话)"), awaitChatbox(1));
    }

    @Test
    public void wordsReplaceWhatIsSelected() throws Exception {
        type("看那个吧");
        EditText input = view(R.id.input);
        // Drawn from right to left
        input.setSelection(3, 1);
        speak();
        tap(R.id.mic);
        idle();
        assertEquals("看这张地图真好看吧", field());
        input.setSelection(8, 1);
        speak();
        tap(R.id.send);
        assertEquals(Collections.singletonList("T(看这张地图真好看吧)"), awaitChatbox(1));
    }

    @Test
    public void sendWhileSpeakingSendsTheWords() throws Exception {
        type("先说一句：");
        answerAfter = 300;
        speak();
        tap(R.id.send);
        assertEquals("", field());
        assertEquals("正在识别，好了就发出…", bar());
        // Meanwhile the next line is typed and sent as always
        type("打字的");
        tap(R.id.send);
        idle();
        assertEquals(Arrays.asList("T(打字的)", "T(先说一句：这张地图真好看)"), awaitChatbox(2));
        assertEquals("", field());
        assertNull(bar());
    }

    @Test
    public void wordsGoOutEvenWhenTheScreenIsGone() throws Exception {
        answerAfter = 300;
        speak();
        tap(R.id.send);
        controller.pause().stop();
        assertEquals(Collections.singletonList("T(这张地图真好看)"), awaitChatbox(1));
        assertEquals(1, engine.lines.size());
        EngineTest.await(() -> vrchat.heard.size() > 2);
        assertEquals("the dots stay on in between", Arrays.asList("/chatbox/typing true",
                "/chatbox/input T(这张地图真好看)", "/chatbox/typing false"), vrchat.heard);
    }

    private List<String> awaitChatbox(int count) throws Exception {
        EngineTest.await(() -> vrchat.chatbox().size() >= count);
        return vrchat.chatbox();
    }

    @Test
    public void leavingTheAppStopsTheMicrophone() throws Exception {
        speak();
        controller.pause().stop();
        idle();
        int recorded = microphone.recorded;
        Thread.sleep(100);
        assertEquals(recorded, microphone.recorded);
        assertEquals("not without the screen", "", field());
        controller.restart().start().resume();
        assertEquals("这张地图真好看", field());
        assertTrue(engine.lines.isEmpty());
    }

    @Test
    public void turningThePhoneDoesNotInterrupt() throws Exception {
        speak();
        controller.recreate();
        assertEquals(Voice.State.LISTENING, voice.state);
        assertEquals("正在听…点发送直接发出，点方块先看文字", bar());
        tap(R.id.mic);
        idle();
        assertEquals("这张地图真好看", field());
    }

    @Test
    public void theSameRecordingCanBeTriedAgain() throws Exception {
        answers = Arrays.asList("503 {}", "429 {}", "200 {\"text\":\"终于好了\"}");
        type("前面");
        speak();
        tap(R.id.send);
        idle();
        assertEquals("语音识别：服务暂时出错，点这里重试", bar());
        assertEquals("typed words come back", "前面", field());
        tap(R.id.voice);
        idle();
        assertEquals("语音识别：请求太频繁或额度用完了，稍后再试，点这里重试", bar());
        tap(R.id.voice);
        idle();
        assertNull(bar());
        assertEquals("前面终于好了", field());
        assertEquals(3, uploads.size());
        String first = uploads.get(0);
        String last = uploads.get(2);
        assertEquals(first.substring(first.indexOf("RIFF"), first.lastIndexOf("\r\n--")),
                last.substring(last.indexOf("RIFF"), last.lastIndexOf("\r\n--")));
        assertTrue("nothing was sent", engine.lines.isEmpty());
    }

    @Test
    public void nobodyListensAtTheOtherEnd() throws Exception {
        engine.store.set("SPEECH.base", "http://127.0.0.1:1/v1");
        speak();
        tap(R.id.mic);
        idle();
        assertEquals("语音识别：连不上服务，请检查手机网络，点这里重试", bar());
        type("算了，打字");
        assertNull("typing goes on without it", bar());
        speak();
        tap(R.id.mic);
        idle();
        assertNotNull(bar());
        // A new try starts from scratch
        engine.store.set("SPEECH.base", service.base());
        speak();
        tap(R.id.mic);
        idle();
        assertNull(bar());
        assertEquals("算了，打字这张地图真好看", field());
    }

    @Test
    public void aSlowServiceIsGivenUp() throws Exception {
        answerAfter = 3000;
        speak();
        tap(R.id.mic);
        EngineTest.await(() -> !uploads.isEmpty());
        shadowOf(controller.get().getMainLooper()).idleFor(Duration.ofMillis(ServiceEar.ANSWER_MS));
        assertEquals("语音识别：服务没有及时回应，点这里重试", bar());
        Thread.sleep(3200);
        shadowOf(controller.get().getMainLooper()).idle();
        assertEquals("too late", "", field());
    }

    @Test
    public void wrongKeysLeadToTheSettings() throws Exception {
        answers = Collections.singletonList("401 {\"error\":{\"message\":\"bad key\"}}");
        speak();
        tap(R.id.mic);
        idle();
        assertEquals("语音识别：密钥不对，点这里打开设置", bar());
        tap(R.id.voice);
        assertNull(bar());
        Intent opened = shadowOf(controller.get()).getNextStartedActivity();
        assertEquals(R.id.speech_heading, opened.getIntExtra(SettingsActivity.HEADING, 0));

        answers = Collections.singletonList("400 {\"error\":{\"message\":\"The audio is too short.\"}}");
        speak();
        tap(R.id.mic);
        idle();
        assertEquals("语音识别：服务没有接受这次请求，点这里打开设置\nThe audio is too short.", bar());
        ScreensTest.picture(controller.get(), "problem");
    }

    @Test
    public void incompleteSettingsAreToldBeforeAnybodySpeaks() {
        Store store = engine.store;
        String[][] all = {{"SPEECH.base", "nowhere to go", "语音识别：接口地址不对，点这里打开设置"},
                {"SPEECH.base", "http://api.example.com", "语音识别：这个接口地址没有加密，会泄露密钥，要用 https 开头的，点这里打开设置"},
                {"speech", "SILICONFLOW", "语音识别：密钥还没填好，点这里打开设置"}};
        store.set("SPEECH.key", "sk-1");
        for (String[] one : all) {
            store.set(one[0], one[1]);
            tap(R.id.mic);
            assertEquals(one[2], bar());
            assertFalse(voice.busy());
        }
        assertEquals(0, microphone.recorded);
    }

    @Test
    public void silenceIsNotSentAnywhere() throws Exception {
        microphone.loudness = 0;
        speak();
        tap(R.id.mic);
        idle();
        assertEquals("没听到声音，麦克风可能被关掉或被别的应用占用了", bar());
        assertTrue(uploads.isEmpty());
        microphone.broken = true;
        tap(R.id.mic);
        idle();
        assertEquals("麦克风打不开，可能正被别的应用占用", bar());
    }

    @Test
    public void nothingUnderstoodIsSaid() throws Exception {
        answers = Collections.singletonList("200 {\"text\":\"❓\"}");
        speak();
        tap(R.id.send);
        idle();
        assertEquals("没听清，再说一次", bar());
        assertTrue(engine.lines.isEmpty());
        tap(R.id.voice);
        assertNull(bar());
        assertNull(shadowOf(controller.get()).getNextStartedActivity());
    }

    @Test
    public void aMinuteIsTheLimit() throws Exception {
        microphone.faster = 100;
        tap(R.id.mic);
        idle();
        assertEquals("这张地图真好看", field());
        assertEquals(Recording.LONGEST, microphone.recorded);
        assertEquals(Recording.LONGEST, uploads.get(0).lastIndexOf("\r\n--") - uploads.get(0).indexOf("RIFF") - 44);
    }

    @Test
    public void recognizingCanBeCancelled() throws Exception {
        answerAfter = 500;
        type("留着");
        speak();
        tap(R.id.send);
        EngineTest.await(() -> !uploads.isEmpty());
        tap(R.id.mic);
        assertFalse(voice.busy());
        assertNull(bar());
        assertEquals("留着", field());
        Thread.sleep(700);
        shadowOf(controller.get().getMainLooper()).idle();
        assertEquals("留着", field());
        assertTrue(engine.lines.isEmpty());
    }

    @Test
    public void theMicrophoneIsAskedForWhenItIsNeeded() throws Exception {
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.RECORD_AUDIO);
        MainActivity activity = controller.get();
        tap(R.id.mic);
        assertEquals(Collections.singletonList(Manifest.permission.RECORD_AUDIO),
                Arrays.asList(shadowOf(activity).getLastRequestedPermission().requestedPermissions));
        assertFalse(voice.busy());
        String[] asked = {Manifest.permission.RECORD_AUDIO};
        activity.onRequestPermissionsResult(0, new String[0], new int[0]);
        assertNull(bar());
        activity.onRequestPermissionsResult(0, asked, new int[]{PackageManager.PERMISSION_DENIED});
        assertEquals("没有麦克风权限，点这里去打开", bar());
        tap(R.id.voice);
        Intent opened = shadowOf(activity).getNextStartedActivity();
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, opened.getAction());
        assertEquals("package:app.suishouyi", opened.getDataString());

        controller.pause();
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO);
        activity.onRequestPermissionsResult(0, asked, new int[]{PackageManager.PERMISSION_GRANTED});
        assertFalse("not behind the question", voice.busy());
        controller.resume();
        assertEquals(Voice.State.LISTENING, voice.state);
        tap(R.id.mic);
        idle();
        controller.pause().resume();
        assertFalse("only once", voice.busy());
    }

    // The phone's own recognition

    private ShadowSpeechRecognizer phone() {
        ShadowPackageManager packages = shadowOf(RuntimeEnvironment.getApplication().getPackageManager());
        ComponentName name = new ComponentName("com.example.assistant", "com.example.assistant.Recognition");
        packages.addServiceIfNotPresent(name);
        packages.addIntentFilterForService(name, new IntentFilter(RecognitionService.SERVICE_INTERFACE));
        Settings.Secure.putString(RuntimeEnvironment.getApplication().getContentResolver(), "voice_recognition_service",
                name.flattenToShortString());
        engine.store.setSpeechKind(Speech.Kind.PHONE);
        tap(R.id.mic);
        SpeechRecognizer latest = ShadowSpeechRecognizer.getLatestSpeechRecognizer();
        assertNotNull(bar(), latest);
        return shadowOf(latest);
    }

    private static Bundle heard(String... texts) {
        Bundle results = new Bundle();
        results.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, new ArrayList<>(Arrays.asList(texts)));
        return results;
    }

    @Test
    public void thePhoneShowsWordsWhileTheyAreSpoken() throws Exception {
        type("I think");
        engine.store.set("source", "en");
        ShadowSpeechRecognizer phone = phone();
        List<ServiceConnection> direct = shadowOf(RuntimeEnvironment.getApplication()).getBoundServiceConnections();
        assertEquals("newer systems have to be shown who is speaking",
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? 1 : 0, direct.size());
        Intent wishes = phone.getLastRecognizerIntent();
        assertEquals("en-US", wishes.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE));
        assertTrue(wishes.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false));
        phone.triggerOnReadyForSpeech(new Bundle());
        phone.triggerOnRmsChanged(4);
        assertEquals(5000, view(R.id.voice).getBackground().getLevel());
        phone.triggerOnPartialResults(heard("it is"));
        assertEquals("it is", bar());
        phone.triggerOnPartialResults(heard(""));
        assertEquals("it is", bar());
        assertEquals("I think", field());
        String many = String.join(" ", Collections.nCopies(60, "word")) + " the end";
        phone.triggerOnPartialResults(heard(many));
        shadowOf(controller.get().getMainLooper()).idle();
        TextView bar = view(R.id.voice);
        bar.getViewTreeObserver().dispatchOnPreDraw();
        assertEquals(many, bar());
        assertTrue(bar.getLineCount() > 4);
        int seen = bar.getScrollY() + bar.getHeight() - bar.getPaddingTop() - bar.getPaddingBottom();
        assertTrue("the latest words are in sight: " + seen, seen >= bar.getLayout().getHeight());
        ScreensTest.picture(controller.get(), "words");
        phone.triggerOnEndOfSpeech();
        assertEquals(Voice.State.RECOGNIZING, voice.state);
        phone.triggerOnResults(heard("it is nice", "it is ice"));
        assertEquals("I think it is nice", field());
        assertNull(bar());
        assertTrue(phone.isDestroyed());
        assertTrue(shadowOf(RuntimeEnvironment.getApplication()).getBoundServiceConnections().isEmpty());
        assertEquals(0, microphone.recorded);
    }

    @Test
    public void sendingWorksWithThePhoneToo() throws Exception {
        ShadowSpeechRecognizer phone = phone();
        phone.triggerOnReadyForSpeech(new Bundle());
        phone.triggerOnPartialResults(heard("晚上好"));
        tap(R.id.send);
        assertEquals("晚上好", bar());
        // Some only say what they understood while listening
        phone.triggerOnResults(heard());
        assertEquals(Collections.singletonList("T(晚上好)"), awaitChatbox(1));
    }

    @Test
    public void phonesThatKeepTheirRecognitionToThemselves() throws Exception {
        engine.store.setSpeechKind(Speech.Kind.PHONE);
        tap(R.id.mic);
        assertEquals("这部手机没有开放自带的语音识别，点这里换一个", bar());
        assertFalse(voice.busy());

        int[] errors = {SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED};
        String[] reasons = {"错误 5", "连不上网络", "没有权限", "不支持简体中文"};
        for (int i = 0; i < errors.length; i++) {
            ShadowSpeechRecognizer phone = phone();
            phone.triggerOnError(errors[i]);
            assertEquals("手机自带的语音识别用不了（" + reasons[i] + "），点这里换一个", bar());
            assertTrue(phone.isDestroyed());
        }
        phone();
        shadowOf(controller.get().getMainLooper()).idleFor(Duration.ofSeconds(5));
        assertEquals("手机自带的语音识别用不了（没有回应），点这里换一个", bar());

        ShadowSpeechRecognizer phone = phone();
        phone.triggerOnReadyForSpeech(new Bundle());
        shadowOf(controller.get().getMainLooper()).idleFor(Duration.ofSeconds(20));
        assertEquals("may listen as long as it likes", Voice.State.LISTENING, voice.state);
        phone.triggerOnError(SpeechRecognizer.ERROR_NO_MATCH);
        assertEquals("没听清，再说一次", bar());

        // Words that were understood before it broke are kept
        phone = phone();
        phone.triggerOnReadyForSpeech(new Bundle());
        phone.triggerOnPartialResults(heard("说到一半"));
        phone.triggerOnError(SpeechRecognizer.ERROR_NETWORK_TIMEOUT);
        assertEquals("说到一半", field());
        assertNull(bar());
    }

    @Test
    public void phonesAreAskedForACountryToo() {
        String[][] all = {{"zh-CN", "zh-CN"}, {"zh-TW", "zh-TW"}, {"en", "en-US"}, {"ja", "ja-JP"}, {"ko", "ko-KR"}, {"pt", "pt-BR"},
                {"uk", "uk-UA"}};
        for (String[] one : all) assertEquals(one[1], PhoneEar.locale(one[0]));
        engine.store.set("source", Languages.AUTO);
        assertFalse(phone().getLastRecognizerIntent().hasExtra(RecognizerIntent.EXTRA_LANGUAGE));
    }

    @Test
    public void theTranslatingServiceListensToo() throws Exception {
        Store store = engine.store;
        store.set("speech", "");
        assertEquals(Speech.Kind.PHONE, store.speechKind());
        for (Service.Kind kind : new Service.Kind[]{Service.Kind.DEEPSEEK, Service.Kind.QWEN, Service.Kind.OPENAI,
                Service.Kind.OPENROUTER}) {
            store.setKind(kind);
            assertEquals("no key yet", Speech.Kind.PHONE, store.speechKind());
            store.set(Store.of(kind, "key"), " sk-" + kind + " ");
            assertEquals(kind.name(), store.speechKind().name());
            assertEquals("sk-" + kind, store.speech().key);
        }
        store.setKind(Service.Kind.CUSTOM);
        store.set("CUSTOM.key", "sk-1");
        assertEquals("cannot listen", Speech.Kind.PHONE, store.speechKind());
        store.setSpeechKind(Speech.Kind.QWEN);
        assertEquals("sk-QWEN", store.speech().key);
        store.set("qwen.world", 1);
        assertTrue(store.speech().url.startsWith("https://dashscope-intl."));
    }
}
