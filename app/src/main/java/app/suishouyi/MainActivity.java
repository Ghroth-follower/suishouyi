package app.suishouyi;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;

import java.util.List;
import java.util.function.IntBinaryOperator;

/** Opens ready to type, or to speak. */
public final class MainActivity extends Screen {
    private EditText input;
    private ImageButton mic;
    /** How speaking goes: the words so far on a bar that follows the loudness, or what went wrong. */
    private TextView speaking;
    private TextView status;
    private ListView list;
    private final Lines lines = new Lines();
    /** The microphone was allowed a moment ago. */
    private boolean allowed;
    private boolean inserting;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        Ui.fit(this);
        input = findViewById(R.id.input);
        mic = findViewById(R.id.mic);
        speaking = findViewById(R.id.voice);
        status = findViewById(R.id.status);
        list = findViewById(R.id.lines);
        list.setAdapter(lines);
        list.setEmptyView(findViewById(R.id.empty));
        list.setOnItemClickListener((parent, row, position, id) -> menu(row, engine.lines.get(position)));
        // Wraps long lines while the enter key still sends
        input.setHorizontallyScrolling(false);
        input.setMaxLines(4);
        input.setOnEditorActionListener((view, action, key) -> {
            boolean enter = key != null && key.getKeyCode() == KeyEvent.KEYCODE_ENTER;
            if (action != EditorInfo.IME_ACTION_SEND && !enter) return false;
            if (key == null || key.getAction() == KeyEvent.ACTION_DOWN) send();
            return true;
        });
        Ui.onTyped(input, text -> {
            engine.composing(!Texts.strip(text).isEmpty());
            if (!inserting) engine.voice.forget();
        });
        mic.setOnClickListener(view -> speak());
        speaking.setOnClickListener(view -> help());
        findViewById(R.id.send).setOnClickListener(view -> send());
        findViewById(R.id.settings).setOnClickListener(view -> openSettings(0));
        status.setOnClickListener(view -> {
            if (engine.choiceNeeded()) Ui.choosePc(this, engine);
            else openSettings(R.id.pc_heading);
        });
        input.requestFocus();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (engine.voice.remedy == Voice.Remedy.PERMISSION && mayListen()) engine.voice.forget();
        list.setSelection(lines.getCount() - 1);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (allowed) engine.voice.start();
        allowed = false;
    }

    @Override
    protected void onStop() {
        // Nobody expects to be heard by an app that is out of sight
        if (!isChangingConfigurations()) engine.voice.finish();
        engine.composing(false);
        super.onStop();
    }

    @Override
    public void changed() {
        showStatus();
        showLanguages();
        showVoice();
        lines.notifyDataSetChanged();
    }

    private void send() {
        String text = input.getText().toString();
        if (engine.voice.busy() && !engine.voice.sending()) {
            engine.voice.send(text.substring(0, selected(Math::min)), text.substring(selected(Math::max)));
            input.setText("");
            return;
        }
        if (Texts.strip(text).isEmpty()) return;
        engine.submit(text);
        input.setText("");
        list.setSelection(lines.getCount() - 1);
    }

    // Speaking

    private boolean mayListen() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void speak() {
        if (engine.voice.state == Voice.State.LISTENING) engine.voice.finish();
        else if (engine.voice.busy()) engine.voice.cancel();
        else if (mayListen()) engine.voice.start();
        else requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 0);
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        // Empty when the question went away without an answer
        if (results.length == 0) return;
        allowed = results[0] == PackageManager.PERMISSION_GRANTED;
        if (!allowed) engine.voice.refused();
    }

    /** What a tap on the bar does. */
    private void help() {
        Voice.Remedy remedy = engine.voice.remedy;
        if (remedy == Voice.Remedy.AGAIN) {
            engine.voice.again();
            return;
        }
        engine.voice.forget();
        if (remedy == Voice.Remedy.SETTINGS) openSettings(R.id.speech_heading);
        if (remedy == Voice.Remedy.PERMISSION) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        }
    }

    private void showVoice() {
        Voice voice = engine.voice;
        String words = voice.take();
        if (words != null) insert(words);
        boolean busy = voice.busy();
        mic.setImageResource(busy ? R.drawable.ic_stop : R.drawable.ic_mic);
        mic.setContentDescription(getString(voice.state == Voice.State.LISTENING ? R.string.stop_listening
                : busy ? R.string.stop_recognizing : R.string.speak));
        speaking.setTextColor(getColor(busy ? R.color.ink : R.color.warn));
        // Of many words the latest are shown, of a long problem the beginning
        speaking.setGravity(busy ? Gravity.BOTTOM : Gravity.TOP);
        speaking.setEllipsize(busy ? null : TextUtils.TruncateAt.END);
        // Reading every word aloud would be heard as speech
        speaking.setAccessibilityLiveRegion(busy ? View.ACCESSIBILITY_LIVE_REGION_NONE
                : View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Ui.show(speaking, busy || !voice.problem.isEmpty());
        findViewById(R.id.root).setKeepScreenOn(busy);
        hearing();
    }

    @Override
    public void hearing() {
        Voice voice = engine.voice;
        speaking.getBackground().setLevel(voice.level);
        String text = voice.problem;
        if (voice.busy()) {
            text = !voice.soFar.isEmpty() ? voice.soFar
                    : getString(voice.state == Voice.State.LISTENING ? R.string.listening
                    : voice.sending() ? R.string.recognizing_to_send : R.string.recognizing);
        }
        if (!text.contentEquals(speaking.getText())) speaking.setText(text);
    }

    private void insert(String words) {
        Editable typed = input.getText();
        int start = selected(Math::min);
        int end = selected(Math::max);
        inserting = true;
        typed.replace(start, end, Texts.between(typed.subSequence(0, start).toString(), words,
                typed.subSequence(end, typed.length()).toString()));
        inserting = false;
    }

    /** The first or the last end of the selection. It may have been drawn from right to left. */
    private int selected(IntBinaryOperator which) {
        return which.applyAsInt(input.getSelectionStart(), input.getSelectionEnd());
    }

    private void openSettings(int heading) {
        startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.HEADING, heading));
    }

    private void showStatus() {
        status.setText(Ui.describe(engine, getResources()));
        boolean lost = engine.choiceNeeded() || engine.missed && engine.pcAddress().isEmpty();
        int color = getColor(engine.pcSeen() ? R.color.accent : lost ? R.color.warn : R.color.quiet);
        status.setCompoundDrawableTintList(ColorStateList.valueOf(color));
    }

    private void showLanguages() {
        List<String> chips = engine.store.chips();
        chips.add(0, Languages.ORIGINAL);
        LinearLayout row = findViewById(R.id.languages);
        // One more for the full list
        while (row.getChildCount() <= chips.size()) row.addView(chip());
        while (row.getChildCount() > chips.size() + 1) row.removeViewAt(0);
        for (int i = 0; i < chips.size(); i++) {
            String language = chips.get(i);
            TextView chip = (TextView) row.getChildAt(i);
            boolean chosen = language.equals(engine.store.target());
            chip.setText(Languages.shown(language, getResources()));
            chip.setSelected(chosen);
            Ui.bold(chip, chosen);
            chip.setOnClickListener(view -> choose(language));
        }
        TextView more = (TextView) row.getChildAt(chips.size());
        more.setText(R.string.more);
        more.setSelected(false);
        Ui.bold(more, false);
        more.setOnClickListener(view -> Ui.pick(this, R.string.translate_into, Ui.languages(getResources()),
                Ui.indexOf(engine.store.target()), index -> choose(Languages.ALL.get(index).code)));
    }

    private void choose(String language) {
        engine.store.choose(language);
        showLanguages();
    }

    private TextView chip() {
        float density = getResources().getDisplayMetrics().density;
        TextView chip = new TextView(this);
        chip.setBackgroundResource(R.drawable.chip);
        chip.setGravity(Gravity.CENTER);
        chip.setMinWidth((int) (56 * density));
        chip.setPadding((int) (14 * density), 0, (int) (14 * density), 0);
        chip.setTextColor(getColorStateList(R.color.chip_text));
        chip.setTextSize(15);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        place.setMarginEnd((int) (8 * density));
        chip.setLayoutParams(place);
        return chip;
    }

    private void menu(View row, Line line) {
        if (line.state == Line.State.WORKING) return;
        PopupMenu menu = new PopupMenu(this, row, Gravity.END);
        if (line.state == Line.State.SENT) {
            menu.getMenu().add(R.string.send_again).setOnMenuItemClickListener(item -> {
                engine.retry(line);
                return true;
            });
        }
        int copy = line.translation.isEmpty() ? R.string.copy : R.string.copy_translation;
        menu.getMenu().add(copy).setOnMenuItemClickListener(item -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("", line.shown()));
            return true;
        });
        menu.getMenu().add(R.string.edit_and_send).setOnMenuItemClickListener(item -> {
            input.setText(line.text);
            input.setSelection(input.length());
            return true;
        });
        menu.show();
    }

    private final class Lines extends BaseAdapter {
        @Override
        public int getCount() {
            return engine == null ? 0 : engine.lines.size();
        }

        @Override
        public Line getItem(int position) {
            return engine.lines.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View row, ViewGroup parent) {
            if (row == null) row = getLayoutInflater().inflate(R.layout.line, parent, false);
            Line line = getItem(position);
            boolean failed = line.state == Line.State.UNTRANSLATED || line.state == Line.State.UNSENT;
            TextView shown = row.findViewById(R.id.shown);
            TextView typed = row.findViewById(R.id.typed);
            TextView state = row.findViewById(R.id.state);
            shown.setText(line.shown());
            typed.setText(line.text);
            Ui.show(typed, !line.translation.isEmpty());
            state.setText(describe(line));
            state.setTextColor(getColor(failed ? R.color.warn : R.color.quiet));
            Ui.show(row.findViewById(R.id.actions), failed);
            row.findViewById(R.id.retry).setOnClickListener(view -> engine.retry(line));
            View original = row.findViewById(R.id.original);
            Ui.show(original, line.state == Line.State.UNTRANSLATED);
            original.setOnClickListener(view -> engine.sendOriginal(line));
            return row;
        }

        private String describe(Line line) {
            switch (line.state) {
                case WORKING:
                    return line.target.isEmpty() || !line.translation.isEmpty() ? getString(R.string.sending)
                            : getString(R.string.translating_into, Languages.shown(line.target, getResources()));
                case SENT:
                    return getString(R.string.sent);
                default:
                    return line.problem.isEmpty() ? getString(R.string.unfinished) : line.problem;
            }
        }
    }
}
