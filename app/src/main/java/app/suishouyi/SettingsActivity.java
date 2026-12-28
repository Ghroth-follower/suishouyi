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

import java.util.Arrays;

/** Every change is kept at once, there is nothing to save. */
public final class SettingsActivity extends Activity implements Engine.Watcher {
    /** Set when the way in was the line about the computer. */
    static final String PC = "pc";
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
    private static final String[] ROUTES = {Service.GEMMA, Service.DEEPSEEK, Service.LUNA};
    private static final String[] ROUTE_NAMES = {"Gemma 4", "DeepSeek V4.1 Flash", "GPT-6 Luna"};
    private static final int[] LINES = {0, 4, 8, 16};
    private static final int[] MINUTES = {1, 10, 30, 120};

    private Engine engine;
    private Store store;
    private EditText key;
    private EditText model;
    private EditText base;
    private EditText extra;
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
        model = findViewById(R.id.model);
        base = findViewById(R.id.base);
        extra = findViewById(R.id.extra);
        keep(key, "key");
        keep(model, "model");
        keep(base, "base");
        keep(extra, "extra");
        findViewById(R.id.key_show).setOnClickListener(view -> hideKey(key.getTransformationMethod() == null));
        findViewById(R.id.service).setOnClickListener(view -> Ui.pick(this, "翻译服务", SERVICES,
                store.kind().ordinal(), index -> {
                    store.setKind(KINDS[index]);
                    showService();
                }));
        findViewById(R.id.variant).setOnClickListener(view -> pickVariant());
        findViewById(R.id.test).setOnClickListener(view -> {
            tell(R.id.test_result, "正在翻译…", true);
            engine.test((result, good) -> tell(R.id.test_result, result, good));
        });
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

        if (state == null && getIntent().getBooleanExtra(PC, false)) {
            ScrollView scroll = findViewById(R.id.scroll);
            View heading = findViewById(R.id.pc_heading);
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
            if (!filling) store.set(Store.of(store.kind(), name), text);
        });
    }

    private void showService() {
        Service.Kind kind = store.kind();
        boolean custom = kind == Service.Kind.CUSTOM;
        Ui.row(findViewById(R.id.service), "当前服务", SERVICES[kind.ordinal()]);
        ((TextView) findViewById(R.id.service_note)).setText(NOTES[kind.ordinal()]);
        filling = true;
        key.setText(store.get(Store.of(kind, "key"), ""));
        model.setText(store.get(Store.of(kind, "model"), ""));
        base.setText(store.get(Store.of(kind, "base"), ""));
        extra.setText(store.get(Store.of(kind, "extra"), ""));
        filling = false;
        hideKey(true);
        ((TextView) findViewById(R.id.key_label)).setText(custom ? "密钥，本地服务可不填" : "密钥");
        ((TextView) findViewById(R.id.model_label)).setText(custom ? "模型，照服务商文档里的名字填" : "模型，留空就用默认的");
        model.setHint(Store.defaultModel(kind));
        Ui.show(findViewById(R.id.base_part), custom);
        Ui.show(findViewById(R.id.extra_part), custom);
        Ui.show(findViewById(R.id.key_part), kind != Service.Kind.INDEX);
        Ui.show(findViewById(R.id.model_part), custom || kind == Service.Kind.DEEPSEEK || kind == Service.Kind.QWEN);
        Ui.show(findViewById(R.id.test_result), false);
        TextView variant = findViewById(R.id.variant);
        Ui.show(variant, kind == Service.Kind.QWEN || kind == Service.Kind.OPENROUTER);
        if (kind == Service.Kind.QWEN) {
            Ui.row(variant, "账号地区", store.qwenWorld() ? "国际站（新加坡）" : "国内（北京）");
        } else if (kind == Service.Kind.OPENROUTER) {
            Ui.row(variant, "模型", ROUTE_NAMES[Arrays.asList(ROUTES).indexOf(store.model(kind))]);
        }
    }

    private void pickVariant() {
        Service.Kind kind = store.kind();
        if (kind == Service.Kind.QWEN) {
            Ui.pick(this, "账号地区", new String[]{"国内（北京）", "国际站（新加坡）"}, store.qwenWorld() ? 1 : 0, index -> {
                store.set("qwen.world", index);
                showService();
            });
        } else {
            Ui.pick(this, "模型", ROUTE_NAMES, Arrays.asList(ROUTES).indexOf(store.model(kind)), index -> {
                store.set(Store.of(kind, "model"), ROUTES[index]);
                showService();
            });
        }
    }

    /** Not a password field, because some phones refuse to paste into those. */
    private void hideKey(boolean hide) {
        key.setTransformationMethod(hide ? PasswordTransformationMethod.getInstance() : null);
        key.setSelection(key.length());
        ((TextView) findViewById(R.id.key_show)).setText(hide ? "显示" : "隐藏");
    }

    private void pickSource() {
        CharSequence[] languages = Ui.languages();
        CharSequence[] choices = new CharSequence[languages.length + 1];
        choices[0] = "自动识别";
        System.arraycopy(languages, 0, choices, 1, languages.length);
        Ui.pick(this, "我打字用的语言", choices, Ui.indexOf(store.source()) + 1, index -> {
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
        Ui.row(findViewById(R.id.source), "我打字用的语言", Languages.chinese(store.source()));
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
