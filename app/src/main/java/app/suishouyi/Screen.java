package app.suishouyi;

import android.app.Activity;
import android.content.Context;

/** Speaks the language of the app, and has its direction and digits too. */
abstract class Screen extends Activity implements Engine.Watcher {
    Engine engine;
    private String language;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        engine = Engine.of(base);
        language = engine.store.language();
        applyOverrideConfiguration(Languages.only(language));
    }

    @Override
    protected void onStart() {
        super.onStart();
        engine.watch(this);
        changed();
        // Another one was chosen on the screen above
        if (!language.equals(engine.store.language())) recreate();
    }

    @Override
    protected void onStop() {
        engine.unwatch(this);
        super.onStop();
    }
}
