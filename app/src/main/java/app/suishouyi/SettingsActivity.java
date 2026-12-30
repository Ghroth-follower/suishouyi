package app.suishouyi;

import android.app.AlertDialog;
import android.os.Bundle;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Collections;
import java.util.Map;

/** Every change is kept at once, there is nothing to save. */
public final class SettingsActivity extends Screen {
    /** The view to show first. */
    static final String HEADING = "heading";
    /** The texts for both are in the same order. */
    private static final Service.Kind[] KINDS = Service.Kind.values();
    private static final Speech.Kind[] EARS = Speech.Kind.values();
    private static final int[] LINES = {0, 4, 8, 16};
    private static final int[] MINUTES = {1, 10, 30, 120};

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
        findViewById(R.id.service).setOnClickListener(view -> Ui.pick(this, R.string.translation, texts(R.array.services),
                store.kind().ordinal(), index -> {
                    store.setKind(KINDS[index]);
                    showService();
                }));
        findViewById(R.id.region).setOnClickListener(view -> pickRegion());
        findViewById(R.id.model).setOnClickListener(view -> pickModel());
        findViewById(R.id.test).setOnClickListener(view -> {
            tell(R.id.test_result, getString(R.string.testing), true);
            engine.test((result, good) -> tell(R.id.test_result, result, good));
        });

        speechBase = findViewById(R.id.speech_base);
        speechKey = findViewById(R.id.speech_key);
        keepSpeech(speechBase, "base");
        keepSpeech(speechKey, "key");
        findViewById(R.id.speech_key_show).setOnClickListener(view ->
                hideKey(speechKey, R.id.speech_key_show, isShown(speechKey)));
        findViewById(R.id.speech).setOnClickListener(view -> Ui.pick(this, R.string.speech, texts(R.array.ears),
                store.speechKind().ordinal(), index -> {
                    store.setSpeechKind(EARS[index]);
                    showSpeech();
                }));
        findViewById(R.id.speech_region).setOnClickListener(view -> pickRegion());
        findViewById(R.id.speech_model).setOnClickListener(view -> pickSpeechModel());
        showService();

        findViewById(R.id.source).setOnClickListener(view -> pickSource());
        findViewById(R.id.app_language).setOnClickListener(view -> pickAppLanguage());
        findViewById(R.id.memory_lines).setOnClickListener(view -> pickNumber(R.string.memory_lines, "memory.lines",
                LINES, store.memoryLines()));
        findViewById(R.id.memory_minutes).setOnClickListener(view -> pickNumber(R.string.memory_time, "memory.minutes",
                MINUTES, store.memoryMinutes()));
        findViewById(R.id.forget).setOnClickListener(view -> new AlertDialog.Builder(this)
                .setMessage(R.string.forget_question)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.forget_yes, (dialog, which) -> engine.clear())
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
        port.setHint(String.valueOf(Store.PORT));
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

        ((TextView) findViewById(R.id.about)).setText(getString(R.string.about_text, BuildConfig.VERSION_NAME));

        View heading = findViewById(getIntent().getIntExtra(HEADING, 0));
        if (state == null && heading != null) {
            ScrollView scroll = findViewById(R.id.scroll);
            scroll.post(() -> scroll.scrollTo(0, heading.getTop()));
        }
    }

    @Override
    public void changed() {
        // The help the other screen points to is right below
        String state = engine.missed && engine.pcAddress().isEmpty() ? getString(R.string.search_again)
                : Ui.describe(engine, getResources());
        Ui.row(findViewById(R.id.pc), R.string.connection, state);
    }

    private String[] texts(int list) {
        return getResources().getStringArray(list);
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
        Ui.row(findViewById(R.id.service), R.string.service, texts(R.array.services)[kind.ordinal()]);
        ((TextView) findViewById(R.id.service_note)).setText(texts(R.array.service_notes)[kind.ordinal()]);
        filling = true;
        key.setText(store.get(Store.of(kind, "key"), ""));
        base.setText(store.get(Store.of(kind, "base"), ""));
        extra.setText(store.get(Store.of(kind, "extra"), ""));
        filling = false;
        hideKey(key, R.id.key_show, true);
        ((TextView) findViewById(R.id.key_label)).setText(custom ? R.string.key_optional : R.string.key);
        Ui.show(findViewById(R.id.base_part), custom);
        Ui.show(findViewById(R.id.extra_part), custom);
        Ui.show(findViewById(R.id.key_part), kind != Service.Kind.INDEX);
        Ui.show(findViewById(R.id.test_result), false);
        TextView region = findViewById(R.id.region);
        Ui.show(region, kind == Service.Kind.QWEN);
        showRegion(region);
        TextView model = findViewById(R.id.model);
        String chosen = store.model(kind);
        Map<String, String> known = Models.known(kind, getResources());
        Ui.show(model, custom || !known.isEmpty());
        Ui.row(model, R.string.model, chosen.isEmpty() ? getString(R.string.model_none) : known.getOrDefault(chosen, chosen));
        showSpeech();
    }

    private void showSpeech() {
        ear = store.speechKind();
        boolean custom = ear == Speech.Kind.CUSTOM;
        // The key is already in the field above
        boolean shared = ear == Speech.Kind.of(store.kind());
        boolean missing = ear == Speech.Kind.PHONE && !PhoneEar.exists(this);
        Ui.row(findViewById(R.id.speech), R.string.service, texts(R.array.ears)[ear.ordinal()]);
        ((TextView) findViewById(R.id.speech_note)).setText(missing ? getString(R.string.ear_missing_note)
                : shared ? getString(R.string.ear_shared_note) : texts(R.array.ear_notes)[ear.ordinal()]);
        filling = true;
        speechBase.setText(store.get(Store.of(ear, "base"), ""));
        speechKey.setText(store.get(Store.of(ear, "key"), ""));
        filling = false;
        hideKey(speechKey, R.id.speech_key_show, true);
        ((TextView) findViewById(R.id.speech_key_label)).setText(custom ? R.string.key_optional : R.string.key);
        Ui.show(findViewById(R.id.speech_base_part), custom);
        Ui.show(findViewById(R.id.speech_key_part), ear != Speech.Kind.PHONE && !shared);
        TextView region = findViewById(R.id.speech_region);
        Ui.show(region, ear == Speech.Kind.QWEN && !shared);
        showRegion(region);
        TextView model = findViewById(R.id.speech_model);
        Ui.show(model, custom);
        Ui.row(model, R.string.model, store.speechModel().isEmpty() ? getString(R.string.speech_model_none)
                : store.speechModel());
    }

    private void showRegion(TextView row) {
        Ui.row(row, R.string.region, texts(R.array.regions)[store.qwenWorld() ? 1 : 0]);
    }

    private void pickRegion() {
        Ui.pick(this, R.string.region, texts(R.array.regions), store.qwenWorld() ? 1 : 0, index -> {
            store.set("qwen.world", index);
            showService();
        });
    }

    private void pickModel() {
        Service.Kind kind = store.kind();
        // OpenRouter needs more than a name, so only those that are prepared
        ModelPicker.Source source = kind == Service.Kind.OPENROUTER ? null : store::models;
        new ModelPicker(this, Models.known(kind, getResources()), store.model(kind), false, source, model -> {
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
        ((TextView) findViewById(button)).setText(hide ? R.string.show : R.string.hide);
    }

    private static boolean isShown(EditText key) {
        return key.getTransformationMethod() == null;
    }

    private void pickSource() {
        CharSequence[] languages = Ui.languages(getResources());
        CharSequence[] choices = new CharSequence[languages.length + 1];
        choices[0] = getString(R.string.auto);
        System.arraycopy(languages, 0, choices, 1, languages.length);
        Ui.pick(this, R.string.source, choices, Ui.indexOf(store.source()) + 1, index -> {
            store.set("source", index == 0 ? Languages.AUTO : Languages.ALL.get(index - 1).code);
            showLanguage();
        });
    }

    private void pickAppLanguage() {
        CharSequence[] choices = new CharSequence[Languages.APP.size() + 1];
        choices[0] = getString(R.string.as_phone);
        for (int i = 1; i < choices.length; i++) choices[i] = Languages.find(Languages.APP.get(i - 1)).own;
        Ui.pick(this, R.string.app_language, choices, Languages.APP.indexOf(store.appLanguage()) + 1, index -> {
            store.set("app.language", index == 0 ? "" : Languages.APP.get(index - 1));
            recreate();
        });
    }

    private void pickNumber(int title, String name, int[] numbers, int current) {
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

    private String describe(boolean lines, int number) {
        if (lines && number == 0) return getString(R.string.memory_none);
        boolean hours = !lines && number >= 60;
        int count = hours ? number / 60 : number;
        return getResources().getQuantityString(lines ? R.plurals.last_lines : hours ? R.plurals.last_hours
                : R.plurals.last_minutes, count, count);
    }

    private void showLanguage() {
        Ui.row(findViewById(R.id.source), R.string.source, Languages.shown(store.source(), getResources()));
        Ui.row(findViewById(R.id.app_language), R.string.app_language, store.appLanguage().isEmpty()
                ? getString(R.string.as_phone) : Languages.find(store.appLanguage()).own);
        Ui.row(findViewById(R.id.memory_lines), R.string.memory_lines, describe(true, store.memoryLines()));
        Ui.row(findViewById(R.id.memory_minutes), R.string.memory_time, describe(false, store.memoryMinutes()));
        Ui.show(findViewById(R.id.memory_minutes), store.memoryLines() > 0);
    }

    private void tell(int id, String text, boolean good) {
        TextView view = findViewById(id);
        view.setText(text);
        view.setTextColor(getColor(good ? R.color.quiet : R.color.warn));
        Ui.show(view, true);
    }
}
