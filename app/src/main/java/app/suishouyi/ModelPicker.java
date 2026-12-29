package app.suishouyi;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Lets the user choose a model: a known one, any that the service has, or one by its name. */
final class ModelPicker {
    interface Source {
        /** Where the service lists its models, or why it cannot be asked yet. */
        Service.Outgoing list() throws Failure;
    }

    interface Chosen {
        void chosen(String model);
    }

    /** More than this are searched instead of read. */
    private static final int SHORT = 12;
    private static final String TITLE = "模型";
    private static final String BY_NAME = "自己填名字";

    private final Activity activity;
    private final Map<String, String> known;
    private final String current;
    private final boolean speech;
    private final Source source;
    private final Chosen chosen;

    /** Without a source there are only the known ones. */
    ModelPicker(Activity activity, Map<String, String> known, String current, boolean speech, Source source,
            Chosen chosen) {
        this.activity = activity;
        this.known = known;
        this.current = current;
        this.speech = speech;
        this.source = source;
        this.chosen = chosen;
    }

    void show() {
        if (known.isEmpty()) {
            ask();
            return;
        }
        List<String> models = new ArrayList<>(known.keySet());
        // Chosen from all there are, or typed in version 1.1
        if (!models.contains(current)) models.add(current);
        List<String> shown = shown(models);
        if (source != null) shown.add("更多…");
        Ui.pick(activity, TITLE, shown.toArray(new String[0]), models.indexOf(current), index -> {
            if (index < models.size()) chosen.chosen(models.get(index));
            else ask();
        });
    }

    private void ask() {
        Service.Outgoing from;
        try {
            from = source.list();
        } catch (Failure notReady) {
            unlisted(notReady);
            return;
        }
        AlertDialog waiting = new AlertDialog.Builder(activity)
                .setMessage("正在读取模型列表…")
                .setNegativeButton("取消", null)
                .show();
        Models.ask(from, speech, (models, failure) -> {
            // The user has left or does not want to wait
            if (activity.isDestroyed() || !waiting.isShowing()) return;
            waiting.dismiss();
            if (failure == null) list(models);
            else unlisted(failure);
        });
    }

    private void list(List<String> models) {
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(TITLE)
                .setNeutralButton(BY_NAME, (dialog, which) -> type())
                .setNegativeButton("取消", null);
        if (models.size() > SHORT) {
            search(models, builder.setView(R.layout.models).show());
            return;
        }
        builder.setSingleChoiceItems(new ArrayAdapter<>(activity, R.layout.model, shown(models)), models.indexOf(current),
                (dialog, index) -> {
                    dialog.dismiss();
                    chosen.chosen(models.get(index));
                }).show();
    }

    private void search(List<String> models, AlertDialog dialog) {
        Ui.aboveKeyboard(dialog);
        ListView list = dialog.findViewById(R.id.models);
        List<String> found = new ArrayList<>(models);
        ArrayAdapter<String> rows = new ArrayAdapter<>(activity, R.layout.model, shown(models));
        list.setAdapter(rows);
        list.setEmptyView(dialog.findViewById(R.id.none));
        list.setOnItemClickListener((parent, row, index, id) -> {
            dialog.dismiss();
            chosen.chosen(found.get(index));
        });
        mark(list, found);
        Ui.onTyped(dialog.findViewById(R.id.search), text -> {
            found.clear();
            for (String model : models) if (matches(model, text)) found.add(model);
            rows.clear();
            rows.addAll(shown(found));
            mark(list, found);
        });
    }

    private void mark(ListView list, List<String> models) {
        int at = models.indexOf(current);
        list.clearChoices();
        if (at >= 0) list.setItemChecked(at, true);
        list.setSelection(Math.max(at, 0));
    }

    /** Whether all the words are in there, in any order. */
    private boolean matches(String model, String words) {
        String text = (model + " " + shown(model)).toLowerCase(Locale.ROOT);
        for (String word : words.toLowerCase(Locale.ROOT).split("\\s+")) if (!text.contains(word)) return false;
        return true;
    }

    private void unlisted(Failure failure) {
        new AlertDialog.Builder(activity)
                .setTitle("读不到模型列表")
                .setMessage(explain(failure, speech))
                .setNeutralButton(BY_NAME, (dialog, which) -> type())
                .setPositiveButton("知道了", null)
                .show();
    }

    static String explain(Failure failure, boolean speech) {
        if (failure.why == Failure.Why.MISSING) return "这个地址没有模型列表。请检查接口地址，或者自己填模型名。";
        if (failure.why == Failure.Why.ANSWER) return "这个服务没有给出模型列表，可以自己填模型名。";
        String text = failure.fullText().replace("请到设置里", "请先在上面");
        return speech ? text.replace("翻译服务", "识别服务") : text;
    }

    private void type() {
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("模型名")
                .setView(R.layout.model_name)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (typed, which) -> {
                    EditText name = ((AlertDialog) typed).findViewById(R.id.name);
                    chosen.chosen(Texts.strip(name.getText().toString()));
                })
                .create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
        EditText name = dialog.findViewById(R.id.name);
        name.setText(current);
        name.setSelection(name.length());
        name.requestFocus();
    }

    private String shown(String model) {
        return known.getOrDefault(model, model);
    }

    private List<String> shown(List<String> models) {
        List<String> shown = new ArrayList<>();
        for (String model : models) shown.add(shown(model));
        return shown;
    }
}
