package app.suishouyi;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.os.Build;
import android.text.Editable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.View;
import android.view.WindowInsets;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** What both screens need. */
final class Ui {
    interface Picked {
        void picked(int index);
    }

    interface Typed {
        void typed(String text);
    }

    /** Keeps the content clear of the bars, the camera and the keyboard. */
    static void fit(Activity activity) {
        // Older versions do this themselves
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        activity.getWindow().setDecorFitsSystemWindows(false);
        activity.findViewById(R.id.root).setOnApplyWindowInsetsListener((root, insets) -> {
            Insets taken = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime()
                    | WindowInsets.Type.displayCutout());
            root.setPadding(taken.left, taken.top, taken.right, taken.bottom);
            return WindowInsets.CONSUMED;
        });
    }

    /** The same for a dialog so high that the keyboard would cover its end and the buttons. */
    static void aboveKeyboard(Dialog dialog) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        View content = dialog.findViewById(android.R.id.content);
        dialog.getWindow().getDecorView().setOnApplyWindowInsetsListener((whole, insets) -> {
            content.setPadding(0, 0, 0, insets.getInsets(WindowInsets.Type.ime()).bottom);
            return whole.onApplyWindowInsets(insets);
        });
    }

    static void pick(Activity activity, String title, CharSequence[] choices, int current, Picked picked) {
        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setSingleChoiceItems(choices, current, (dialog, index) -> {
                    dialog.dismiss();
                    picked.picked(index);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    static void choosePc(Activity activity, Engine engine) {
        List<Discovery.Found> found = new ArrayList<>(engine.found);
        CharSequence[] names = new CharSequence[found.size()];
        for (int i = 0; i < names.length; i++) names[i] = found.get(i).address;
        pick(activity, "发到哪台电脑？", names, -1, index -> engine.choose(found.get(index)));
    }

    /** Where lines go, for the user. */
    static String describe(Engine engine) {
        String address = engine.pcAddress();
        if (engine.pcSeen()) return "VRChat 在 " + address;
        if (engine.choiceNeeded()) {
            return engine.found.size() > 1 ? "找到 " + engine.found.size() + " 台电脑，点这里选一台"
                    : "VRChat 在另一台电脑 " + engine.found.get(0).address + "，点这里换";
        }
        if (address.isEmpty()) return engine.missed ? "没找到电脑，点这里看怎么办" : "正在找电脑上的 VRChat…";
        return "发往 " + address + (engine.missed ? "，没查到 VRChat" : "");
    }

    static CharSequence[] languages() {
        CharSequence[] names = new CharSequence[Languages.ALL.size()];
        for (int i = 0; i < names.length; i++) {
            Languages.Language one = Languages.ALL.get(i);
            names[i] = one.chinese.equals(one.own) ? one.chinese : one.chinese + "  " + one.own;
        }
        return names;
    }

    static int indexOf(String language) {
        for (int i = 0; i < Languages.ALL.size(); i++) {
            if (Languages.ALL.get(i).code.equals(language)) return i;
        }
        return -1;
    }

    /** A setting with its value below. */
    static void row(TextView view, String title, String value) {
        SpannableString text = new SpannableString(title + "\n" + value);
        int start = title.length() + 1;
        text.setSpan(new RelativeSizeSpan(0.875f), start, text.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(view.getContext().getColor(R.color.quiet)), start, text.length(),
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(text);
    }

    static void show(View view, boolean visible) {
        view.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    static void onTyped(TextView field, Typed typed) {
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable text) {
                typed.typed(text.toString());
            }
        });
    }

    static void bold(TextView view, boolean bold) {
        view.setTypeface(null, bold ? Typeface.BOLD : Typeface.NORMAL);
    }

    private Ui() {
    }
}
