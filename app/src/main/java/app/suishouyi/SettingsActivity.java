package app.suishouyi;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Collections;

/** Every change is kept at once, there is nothing to save. */
public final class SettingsActivity extends Activity implements Engine.Watcher {
    /** The view to show first. */
    static final String HEADING = "heading";
    private static final Service.Kind[] KINDS = Service.Kind.values();
    private static final String[] SERVICES = {"免费（哔哩哔哩 Index，不用密钥）", "DeepSeek", "通义千问（阿里云百炼）",
            "OpenAI", "OpenRouter", "其他（兼容 OpenAI 的接口）"};
    private static final String[] NOTES = {
            "PuriPuly 自带的免费选择。这是公共接口，可能限流或停用。",
            "密钥在 platform.deepseek.com 创建，按用量付费。",
            "密钥在阿里云百炼控制台创建，按用量付费。",
            "密钥在 platform.openai.com 创建，按用量付费。手机要能连上 OpenAI。",
            "密钥在 openrouter.ai 创建，按用量付费。手机要能连上 OpenRouter。",
            "硅基流动、火山方舟、智谱等服务，或者电脑上的 Ollama 都可以。"};
    private static final Speech.Kind[] EARS = Speech.Kind.values();
    private static final String[] EAR_NAMES = {"手机自带（不用密钥）", "DeepSeek", "通义千问（阿里云百炼）", "OpenAI",
            "OpenRouter", "硅基流动（SenseVoice，免费）", "其他（兼容 OpenAI 的接口）"};
    private static final String[] EAR_NOTES = {
            "不少国产手机不让别的应用用自带的识别。用不了就在上面换一个。",
            "能听中文、粤语、英语、日语、韩语等 21 种语言。密钥在 platform.deepseek.com 创建，按用量付费。",
            "Qwen-Audio 3.1 ASR，PuriPuly 建议国内用户用这一家。密钥在阿里云百炼控制台创建，按用量付费。",
            "GPT Transcribe。密钥在 platform.openai.com 创建，按用量付费。手机要能连上 OpenAI。",
            "Qwen-Audio 3.1 ASR。密钥在 openrouter.ai 创建，按用量付费。手机要能连上 OpenRouter。",
            "能听中文、粤语、英语、日语和韩语，目前免费。密钥在 cloud.siliconflow.cn 创建。",
            "带 /audio/transcriptions 的服务都可以，包括自己电脑上的。"};
    private static final int[] LINES = {0, 4, 8, 16};
    private static final int[] MINUTES = {1, 10, 30, 120};

    private Engine engine;
    private Store store;
    private EditText key;
    private EditText base;
    private EditText extra;
    private EditText speechBase;
    private EditText speechKey;
    private Speech.Kind ear;
    private boolean filling;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        engine = Engine.of(this);
        store = engine.store;
        setContentView(R.layout.settings);
        Ui.fit(this);
        findViewById(R.id.back).setOnClickListener(view -> finish());

        key = findViewById(R.id.key);
        base = findViewById(R.id.base);
        extra = findViewById(R.id.extra);
        keep(key, "key");
        keep(base, "base");
        keep(extra, "extra");
        findViewById(R.id.key_show).setOnClickListener(view -> hideKey(key, R.id.key_show, isShown(key)));
        findViewById(R.id.service).setOnClickListener(view -> Ui.pick(this, "翻译服务", SERVICES,
                store.kind().ordinal(), index -> {
                    store.setKind(KINDS[index]);
                    showService();
                }));
        findViewById(R.id.region).setOnClickListener(view -> pickRegion());
        findViewById(R.id.model).setOnClickListener(view -> pickModel());
        findViewById(R.id.test).setOnClickListener(view -> {
            tell(R.id.test_result, "正在翻译…", true);
            engine.test((result, good) -> tell(R.id.test_result, result, good));
        });

        speechBase = findViewById(R.id.speech_base);
        speechKey = findViewById(R.id.speech_key);
        keepSpeech(speechBase, "base");
        keepSpeech(speechKey, "key");
        findViewById(R.id.speech_key_show).setOnClickListener(view ->
                hideKey(speechKey, R.id.speech_key_show, isShown(speechKey)));
        findViewById(R.id.speech).setOnClickListener(view -> Ui.pick(this, "语音识别", EAR_NAMES,
                store.speechKind().ordinal(), index -> {
                    store.setSpeechKind(EARS[index]);
                    showSpeech();
                }));
        findViewById(R.id.speech_region).setOnClickListener(view -> pickRegion());
        findViewById(R.id.speech_model).setOnClickListener(view -> pickSpeechModel());
        showService();

        findViewById(R.id.source).setOnClickListener(view -> pickSource());
        findViewById(R.id.memory_lines).setOnClickListener(view -> pickNumber("记住最近几句", "memory.lines",
                LINES, store.memoryLines()));
        findViewById(R.id.memory_minutes).setOnClickListener(view -> pickNumber("记多久", "memory.minutes",
                MINUTES, store.memoryMinutes()));
        findViewById(R.id.forget).setOnClickListener(view -> new AlertDialog.Builder(this)
                .setMessage("清空聊天记录和翻译记忆？")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (dialog, which) -> engine.clear())
                .show());
        showLanguage();

        EditText address = findViewById(R.id.address);
        address.setText(store.address());
        Ui.onTyped(address, text -> {
            store.set("pc.address", text);
            engine.aim();
            changed();
        });
        EditText port = findViewById(R.id.port);
        if (store.port() > 0) port.setText(String.valueOf(store.port()));
        Ui.onTyped(port, text -> {
            int number = text.isEmpty() ? 0 : Integer.parseInt(text);
            store.set("pc.port", number > 65535 ? 0 : number);
            engine.aim();
        });
        findViewById(R.id.pc).setOnClickListener(view -> {
            if (engine.choiceNeeded()) Ui.choosePc(this, engine);
            else engine.searchNow();
            changed();
        });
        findViewById(R.id.test_chatbox).setOnClickListener(view ->
                engine.testChatbox((result, good) -> tell(R.id.chatbox_result, result, good)));
        Switch original = findViewById(R.id.original);
        original.setChecked(store.showOriginal());
        original.setOnCheckedChangeListener((view, on) -> store.set("original", on ? 1 : 0));

        ((TextView) findViewById(R.id.about)).setText(getString(R.string.about, BuildConfig.VERSION_NAME));

        View heading = findViewById(getIntent().getIntExtra(HEADING, 0));
        if (state == null && heading != null) {
            ScrollView scroll = findViewById(R.id.scroll);
            scroll.post(() -> scroll.scrollTo(0, heading.getTop()));
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        engine.watch(this);
        changed();
    }

    @Override
    protected void onStop() {
        engine.unwatch(this);
        super.onStop();
    }

    @Override
    public void changed() {
        // The help the other screen points to is right below
        String state = engine.missed && engine.pcAddress().isEmpty() ? "没找到，点这里再找一次" : Ui.describe(engine);
        Ui.row(findViewById(R.id.pc), "连接", state);
    }

    private void keep(EditText field, String name) {
        Ui.onTyped(field, text -> {
            if (filling) return;
            store.set(Store.of(store.kind(), name), text);
            // The first key may be good for speech as well
            if (ear != store.speechKind()) showSpeech();
        });
    }

    private void keepSpeech(EditText field, String name) {
        Ui.onTyped(field, text -> {
            if (!filling) store.set(Store.of(store.speechKind(), name), text);
        });
    }

    private void showService() {
        Service.Kind kind = store.kind();
        boolean custom = kind == Service.Kind.CUSTOM;
        Ui.row(findViewById(R.id.service), "当前服务", SERVICES[kind.ordinal()]);
        ((TextView) findViewById(R.id.service_note)).setText(NOTES[kind.ordinal()]);
        filling = true;
        key.setText(store.get(Store.of(kind, "key"), ""));
        base.setText(store.get(Store.of(kind, "base"), ""));
        extra.setText(store.get(Store.of(kind, "extra"), ""));
        filling = false;
        hideKey(key, R.id.key_show, true);
        ((TextView) findViewById(R.id.key_label)).setText(custom ? "密钥，本地服务可不填" : "密钥");
        Ui.show(findViewById(R.id.base_part), custom);
        Ui.show(findViewById(R.id.extra_part), custom);
        Ui.show(findViewById(R.id.key_part), kind != Service.Kind.INDEX);
        Ui.show(findViewById(R.id.test_result), false);
        TextView region = findViewById(R.id.region);
        Ui.show(region, kind == Service.Kind.QWEN);
        showRegion(region);
        TextView model = findViewById(R.id.model);
        String chosen = store.model(kind);
        Ui.show(model, custom || !Models.known(kind).isEmpty());
        Ui.row(model, "模型", chosen.isEmpty() ? "没选，点这里选" : Models.known(kind).getOrDefault(chosen, chosen));
        showSpeech();
    }

    private void showSpeech() {
        ear = store.speechKind();
        boolean custom = ear == Speech.Kind.CUSTOM;
        // The key is already in the field above
        boolean shared = ear == Speech.Kind.of(store.kind());
        boolean missing = ear == Speech.Kind.PHONE && !PhoneEar.exists(this);
        Ui.row(findViewById(R.id.speech), "当前服务", EAR_NAMES[ear.ordinal()]);
        ((TextView) findViewById(R.id.speech_note)).setText(missing ? "这部手机没有开放自带的语音识别，请在上面换一个。"
                : shared ? "和翻译用同一个密钥，按用量付费。" : EAR_NOTES[ear.ordinal()]);
        filling = true;
        speechBase.setText(store.get(Store.of(ear, "base"), ""));
        speechKey.setText(store.get(Store.of(ear, "key"), ""));
        filling = false;
        hideKey(speechKey, R.id.speech_key_show, true);
        ((TextView) findViewById(R.id.speech_key_label)).setText(custom ? "密钥，本地服务可不填" : "密钥");
        Ui.show(findViewById(R.id.speech_base_part), custom);
        Ui.show(findViewById(R.id.speech_key_part), ear != Speech.Kind.PHONE && !shared);
        TextView region = findViewById(R.id.speech_region);
        Ui.show(region, ear == Speech.Kind.QWEN && !shared);
        showRegion(region);
        TextView model = findViewById(R.id.speech_model);
        Ui.show(model, custom);
        Ui.row(model, "模型", store.speechModel().isEmpty() ? "没选，自己电脑上的服务可以不选" : store.speechModel());
    }

    private void showRegion(TextView row) {
        Ui.row(row, "账号地区", store.qwenWorld() ? "国际站（新加坡）" : "国内（北京）");
    }

    private void pickRegion() {
        Ui.pick(this, "账号地区", new String[]{"国内（北京）", "国际站（新加坡）"}, store.qwenWorld() ? 1 : 0, index -> {
            store.set("qwen.world", index);
            showService();
        });
    }

    private void pickModel() {
        Service.Kind kind = store.kind();
        // OpenRouter needs more than a name, so only those that are prepared
        ModelPicker.Source source = kind == Service.Kind.OPENROUTER ? null : store::models;
        new ModelPicker(this, Models.known(kind), store.model(kind), false, source, model -> {
            // Whoever takes the usual one gets the next version's as well
            store.set(Store.of(kind, "model"), model.equals(Store.defaultModel(kind)) ? "" : model);
            showService();
        }).show();
    }

    private void pickSpeechModel() {
        new ModelPicker(this, Collections.emptyMap(), store.speechModel(), true, store::speechModels, model -> {
            store.set(Store.of(Speech.Kind.CUSTOM, "model"), model);
            showSpeech();
        }).show();
    }

    /** Not a password field, because some phones refuse to paste into those. */
    private void hideKey(EditText key, int button, boolean hide) {
        key.setTransformationMethod(hide ? PasswordTransformationMethod.getInstance() : null);
        key.setSelection(key.length());
        ((TextView) findViewById(button)).setText(hide ? "显示" : "隐藏");
    }

    private static boolean isShown(EditText key) {
        return key.getTransformationMethod() == null;
    }

    private void pickSource() {
        CharSequence[] languages = Ui.languages();
        CharSequence[] choices = new CharSequence[languages.length + 1];
        choices[0] = "自动识别";
        System.arraycopy(languages, 0, choices, 1, languages.length);
        Ui.pick(this, "我打字和说话用的语言", choices, Ui.indexOf(store.source()) + 1, index -> {
            store.set("source", index == 0 ? Languages.AUTO : Languages.ALL.get(index - 1).code);
            showLanguage();
        });
    }

    private void pickNumber(String title, String name, int[] numbers, int current) {
        CharSequence[] choices = new CharSequence[numbers.length];
        int chosen = -1;
        for (int i = 0; i < numbers.length; i++) {
            choices[i] = describe(numbers == LINES, numbers[i]);
            if (numbers[i] == current) chosen = i;
        }
        Ui.pick(this, title, choices, chosen, index -> {
            store.set(name, numbers[index]);
            showLanguage();
        });
    }

    private static String describe(boolean lines, int number) {
        if (lines) return number == 0 ? "不记" : number + " 句";
        return number >= 60 ? number / 60 + " 小时内" : number + " 分钟内";
    }

    private void showLanguage() {
        Ui.row(findViewById(R.id.source), "我打字和说话用的语言", Languages.chinese(store.source()));
        Ui.row(findViewById(R.id.memory_lines), "记住最近几句", describe(true, store.memoryLines()));
        Ui.row(findViewById(R.id.memory_minutes), "记多久", describe(false, store.memoryMinutes()));
        Ui.show(findViewById(R.id.memory_minutes), store.memoryLines() > 0);
    }

    private void tell(int id, String text, boolean good) {
        TextView view = findViewById(id);
        view.setText(text);
        view.setTextColor(getColor(good ? R.color.quiet : R.color.warn));
        Ui.show(view, true);
    }
}
