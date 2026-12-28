package app.suishouyi;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;

import java.util.List;

/** Opens ready to type. */
public final class MainActivity extends Activity implements Engine.Watcher {
    private Engine engine;
    private EditText input;
    private TextView status;
    private ListView list;
    private final Lines lines = new Lines();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        engine = Engine.of(this);
        setContentView(R.layout.main);
        Ui.fit(this);
        input = findViewById(R.id.input);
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
        Ui.onTyped(input, text -> engine.composing(!Texts.strip(text).isEmpty()));
        findViewById(R.id.send).setOnClickListener(view -> send());
        findViewById(R.id.settings).setOnClickListener(view -> openSettings(false));
        status.setOnClickListener(view -> {
            if (engine.choiceNeeded()) Ui.choosePc(this, engine);
            else openSettings(true);
        });
        input.requestFocus();
    }

    @Override
    protected void onStart() {
        super.onStart();
        engine.watch(this);
        changed();
        list.setSelection(lines.getCount() - 1);
    }

    @Override
    protected void onStop() {
        engine.composing(false);
        engine.unwatch(this);
        super.onStop();
    }

    @Override
    public void changed() {
        showStatus();
        showLanguages();
        lines.notifyDataSetChanged();
    }

    private void send() {
        String text = input.getText().toString();
        if (Texts.strip(text).isEmpty()) return;
        engine.submit(text);
        input.setText("");
        list.setSelection(lines.getCount() - 1);
    }

    private void openSettings(boolean pc) {
        startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.PC, pc));
    }

    private void showStatus() {
        status.setText(Ui.describe(engine));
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
            chip.setText(Languages.chinese(language));
            chip.setSelected(chosen);
            Ui.bold(chip, chosen);
            chip.setOnClickListener(view -> choose(language));
        }
        TextView more = (TextView) row.getChildAt(chips.size());
        more.setText("更多…");
        more.setSelected(false);
        Ui.bold(more, false);
        more.setOnClickListener(view -> Ui.pick(this, "翻译成", Ui.languages(), Ui.indexOf(engine.store.target()),
                index -> choose(Languages.ALL.get(index).code)));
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
            menu.getMenu().add("再发一次").setOnMenuItemClickListener(item -> {
                engine.retry(line);
                return true;
            });
        }
        menu.getMenu().add(line.translation.isEmpty() ? "复制" : "复制译文").setOnMenuItemClickListener(item -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("", line.shown()));
            return true;
        });
        menu.getMenu().add("改一改再发").setOnMenuItemClickListener(item -> {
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
                    return line.target.isEmpty() || !line.translation.isEmpty() ? "发送中…"
                            : "正在翻译成" + Languages.chinese(line.target) + "…";
                case SENT:
                    return "已发出";
                default:
                    return line.problem;
            }
        }
    }
}
