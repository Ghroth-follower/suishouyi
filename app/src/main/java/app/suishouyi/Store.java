package app.suishouyi;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.os.LocaleList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Settings and recent lines. They stay in the app's own storage and out of backups. */
final class Store {
    static final int PORT = 9000;
    private static final int LINES = 50;
    private static final int CHIPS = 6;

    private final Context context;
    private final SharedPreferences saved;

    Store(Context context) {
        this.context = context;
        saved = context.getSharedPreferences("app", Context.MODE_PRIVATE);
        if (!saved.contains("source")) begin();
    }

    /** Suits the settings to the phone. Until version 1.2 everybody began with Chinese, and whoever did keeps it. */
    private void begin() {
        // The resources would tell the first language that the app itself knows, not the user's first
        String own = saved.getAll().isEmpty() ? Languages.of(LocaleList.getDefault().get(0)) : "zh-CN";
        set("source", own);
        if (!own.equals("zh-CN")) set("qwen.world", 1);
    }

    String get(String name, String otherwise) {
        return saved.getString(name, otherwise);
    }

    void set(String name, String value) {
        saved.edit().putString(name, value).apply();
    }

    int number(String name, int otherwise) {
        return saved.getInt(name, otherwise);
    }

    void set(String name, int value) {
        saved.edit().putInt(name, value).apply();
    }

    // Languages

    String target() {
        return get("target", Languages.usual(source()).get(0));
    }

    String source() {
        return get("source", Languages.AUTO);
    }

    /** Languages one tap away. */
    List<String> chips() {
        return new ArrayList<>(Arrays.asList(get("chips", String.join(",", Languages.usual(source()))).split(",")));
    }

    void choose(String target) {
        set("target", target);
        List<String> chips = chips();
        if (target.isEmpty() || chips.contains(target)) return;
        chips.add(0, target);
        while (chips.size() > CHIPS) chips.remove(chips.size() - 1);
        set("chips", String.join(",", chips));
    }

    /** What the app itself was told to speak. Empty is the phone's language. */
    String appLanguage() {
        return get("app.language", "");
    }

    /** One of {@link Languages#APP}, also on a phone in any other language. */
    String language() {
        return appLanguage().isEmpty() ? context.getString(R.string.language) : appLanguage();
    }

    /** The app's words for everything that is no screen and so has none of its own. */
    Resources texts() {
        return context.createConfigurationContext(Languages.only(language())).getResources();
    }

    // Translation

    Service.Kind kind() {
        return Service.Kind.valueOf(get("service", Service.Kind.INDEX.name()));
    }

    void setKind(Service.Kind kind) {
        set("service", kind.name());
    }

    /** Settings that every service has its own of. */
    static String of(Service.Kind kind, String name) {
        return kind.name() + "." + name;
    }

    String key(Service.Kind kind) {
        return Texts.strip(get(of(kind, "key"), ""));
    }

    static String defaultModel(Service.Kind kind) {
        switch (kind) {
            case DEEPSEEK: return Service.DEEPSEEK_MODEL;
            case QWEN: return Service.QWEN_MODEL;
            case OPENAI: return "gpt-6-luna";
            case OPENROUTER: return Service.GEMMA;
            default: return "";
        }
    }

    String model(Service.Kind kind) {
        String model = Texts.strip(get(of(kind, "model"), ""));
        return model.isEmpty() ? defaultModel(kind) : model;
    }

    boolean qwenWorld() {
        return number("qwen.world", 0) == 1;
    }

    /** The chosen service, ready to be asked. */
    Service service() throws Failure {
        Service.Kind kind = kind();
        if (kind == Service.Kind.INDEX) return Service.index();
        String key = key(kind);
        if (kind != Service.Kind.CUSTOM) {
            if (key.isEmpty()) throw Failure.setup(R.string.setup_no_key);
            return new Service(kind, key, model(kind),
                    qwenWorld() ? Service.QWEN_WORLD : Service.QWEN_CHINA, null);
        }
        String base = usable(get(of(kind, "base"), ""), "/chat/completions", key);
        if (model(kind).isEmpty()) throw Failure.setup(R.string.setup_no_model);
        Map<String, Object> extra = Service.extra(get(of(kind, "extra"), ""));
        if (extra == null) throw Failure.setup(R.string.setup_extra);
        return new Service(kind, key, model(kind), base, extra);
    }

    /** Where the chosen service lists its models. */
    Service.Outgoing models() throws Failure {
        Service.Kind kind = kind();
        String key = key(kind);
        if (kind == Service.Kind.CUSTOM) {
            return Models.request(usable(get(of(kind, "base"), ""), "/chat/completions", key), key);
        }
        if (key.isEmpty()) throw Failure.setup(R.string.setup_no_key);
        return Models.request(kind == Service.Kind.DEEPSEEK ? Service.DEEPSEEK_BASE
                : qwenWorld() ? Service.QWEN_WORLD : Service.QWEN_CHINA, key);
    }

    /** People leave out https:// or copy the whole path. */
    static String customBase(String typed, String path) {
        String address = Texts.strip(typed);
        if (address.isEmpty()) return null;
        if (!address.contains("://")) address = (Service.isNearby("http://" + address) ? "http://" : "https://") + address;
        String base = Service.base(address);
        return base != null && base.endsWith(path) ? base.substring(0, base.length() - path.length()) : base;
    }

    private static String usable(String typed, String path, String key) throws Failure {
        if (Texts.strip(typed).isEmpty()) throw Failure.setup(R.string.setup_no_base);
        String base = customBase(typed, path);
        if (base == null) throw Failure.setup(R.string.setup_base);
        if (base.startsWith("http:") && !key.isEmpty() && !Service.isNearby(base)) {
            throw Failure.setup(R.string.setup_open);
        }
        return base;
    }

    // Speech

    /** Until the user chooses, the service that translates does this as well if it can. */
    Speech.Kind speechKind() {
        String chosen = get("speech", "");
        if (!chosen.isEmpty()) return Speech.Kind.valueOf(chosen);
        Speech.Kind same = Speech.Kind.of(kind());
        return same == null || key(kind()).isEmpty() ? Speech.Kind.PHONE : same;
    }

    void setSpeechKind(Speech.Kind kind) {
        set("speech", kind.name());
    }

    /** The same names as in {@link #of} for services that translate too, so each key is typed once. */
    static String of(Speech.Kind kind, String name) {
        return (kind == Speech.Kind.CUSTOM ? "SPEECH" : kind.name()) + "." + name;
    }

    /** The chosen service, ready to be asked. */
    Speech speech() throws Failure {
        Speech.Kind kind = speechKind();
        String key = Texts.strip(get(of(kind, "key"), ""));
        if (kind != Speech.Kind.CUSTOM) {
            if (key.isEmpty()) throw Failure.setup(R.string.setup_no_key);
            return Speech.known(kind, key, qwenWorld());
        }
        String base = usable(get(of(kind, "base"), ""), Speech.PATH, key);
        return Speech.custom(base, key, speechModel());
    }

    /** Of a custom service. The others have only one. May be empty. */
    String speechModel() {
        return Texts.strip(get(of(Speech.Kind.CUSTOM, "model"), ""));
    }

    Service.Outgoing speechModels() throws Failure {
        String key = Texts.strip(get(of(Speech.Kind.CUSTOM, "key"), ""));
        return Models.request(Speech.versioned(usable(get(of(Speech.Kind.CUSTOM, "base"), ""), Speech.PATH, key)), key);
    }

    // Memory

    int memoryLines() {
        return number("memory.lines", 8);
    }

    int memoryMinutes() {
        return number("memory.minutes", 10);
    }

    List<Line> lines() {
        List<Line> lines = new ArrayList<>();
        try {
            List<Object> all = Json.array(Json.parse(get("lines", "[]")));
            for (Object line : all) lines.add(Line.load(line));
        } catch (Json.Invalid | RuntimeException unreadable) {
            lines.clear();
        }
        return lines;
    }

    void save(List<Line> lines) {
        while (lines.size() > LINES) lines.remove(0);
        List<Object> all = new ArrayList<>();
        for (Line line : lines) all.add(line.save());
        set("lines", Json.write(all));
    }

    // PC

    /** Typed by the user. Empty means it is looked for. */
    String address() {
        return Texts.strip(get("pc.address", ""));
    }

    int port() {
        return number("pc.port", 0);
    }

    boolean showOriginal() {
        return number("original", 0) == 1;
    }
}
