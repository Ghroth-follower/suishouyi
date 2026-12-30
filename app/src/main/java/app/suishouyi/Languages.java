package app.suishouyi;

import android.content.res.Configuration;
import android.content.res.Resources;
import android.icu.text.DisplayContext;
import android.icu.text.LocaleDisplayNames;
import android.icu.util.ULocale;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** The 35 languages PuriPuly offers. {@link #name} is what its prompts call them. */
final class Languages {
    /** Lets the model tell the language of the text. */
    static final String AUTO = "auto";
    /** As a target: send the text as typed. */
    static final String ORIGINAL = "";
    /** Those the app itself speaks. On a phone in any other it speaks the first. */
    static final List<String> APP = Collections.unmodifiableList(Arrays.asList("en", "zh-CN", "zh-TW", "ja", "ko"));

    static final class Language {
        final String code;
        final String name;
        final String own;

        Language(String code, String name, String own) {
            this.code = code;
            this.name = name;
            this.own = own;
        }
    }

    /** In the order of the picker. */
    static final List<Language> ALL = new ArrayList<>();

    private static void add(String code, String name, String own) {
        ALL.add(new Language(code, name, own));
    }

    static {
        add("en", "English", "English");
        add("ja", "Japanese", "日本語");
        add("ko", "Korean", "한국어");
        add("zh-CN", "Chinese (Simplified)", "简体中文");
        add("zh-TW", "Chinese (Traditional)", "繁體中文");
        add("ru", "Russian", "Русский");
        add("es", "Spanish", "Español");
        add("fr", "French", "Français");
        add("de", "German", "Deutsch");
        add("pt", "Portuguese", "Português");
        add("it", "Italian", "Italiano");
        add("th", "Thai", "ไทย");
        add("vi", "Vietnamese", "Tiếng Việt");
        add("id", "Indonesian", "Bahasa Indonesia");
        add("ms", "Malay", "Bahasa Melayu");
        add("ar", "Arabic", "العربية");
        add("hi", "Hindi", "हिन्दी");
        add("tr", "Turkish", "Türkçe");
        add("pl", "Polish", "Polski");
        add("nl", "Dutch", "Nederlands");
        add("sv", "Swedish", "Svenska");
        add("no", "Norwegian", "Norsk");
        add("da", "Danish", "Dansk");
        add("fi", "Finnish", "Suomi");
        add("uk", "Ukrainian", "Українська");
        add("cs", "Czech", "Čeština");
        add("sk", "Slovak", "Slovenčina");
        add("hu", "Hungarian", "Magyar");
        add("ro", "Romanian", "Română");
        add("bg", "Bulgarian", "Български");
        add("el", "Greek", "Ελληνικά");
        add("ca", "Catalan", "Català");
        add("et", "Estonian", "Eesti");
        add("lv", "Latvian", "Latviešu");
        add("lt", "Lithuanian", "Lietuvių");
    }

    static Language find(String code) {
        for (Language language : ALL) if (language.code.equals(code)) return language;
        String base = base(code);
        for (Language language : ALL) if (language.code.equals(base)) return language;
        return null;
    }

    private static String base(String code) {
        return code.split("-", 2)[0].toLowerCase(Locale.ROOT);
    }

    static String name(String code) {
        Language language = find(code);
        return language == null ? "English" : language.name;
    }

    /** What the user calls it. The phone knows that in every language. */
    static String shown(String code, Resources texts) {
        if (code.equals(ORIGINAL)) return texts.getString(R.string.original);
        if (code.equals(AUTO)) return texts.getString(R.string.auto);
        String written = code.equals("zh-CN") ? "zh-Hans" : code.equals("zh-TW") ? "zh-Hant" : code;
        // As the texts around it, which are not always in the phone's language
        ULocale reader = ULocale.forLanguageTag(texts.getString(R.string.language));
        return LocaleDisplayNames.getInstance(reader, DisplayContext.DIALECT_NAMES,
                DisplayContext.CAPITALIZATION_FOR_UI_LIST_OR_MENU).localeDisplayName(ULocale.forLanguageTag(written));
    }

    /** What somebody whose phone is in this language most likely types. */
    static String of(Locale phone) {
        ULocale likely = ULocale.addLikelySubtags(ULocale.forLanguageTag(phone.toLanguageTag()));
        String code = likely.getLanguage();
        if (code.equals("zh")) return likely.getScript().equals("Hant") ? "zh-TW" : "zh-CN";
        // The two ways to write Norwegian
        if (code.equals("nb") || code.equals("nn")) return "no";
        return find(code) == null ? AUTO : code;
    }

    /** What is spoken most in VRChat, except by those who speak this. */
    static List<String> usual(String own) {
        List<String> usual = new ArrayList<>(Arrays.asList("en", "ja", "ko", "zh-CN"));
        usual.removeIf(one -> base(one).equals(base(own)));
        return usual;
    }

    /** Makes a context speak this instead of the phone's language. */
    static Configuration only(String code) {
        Configuration only = new Configuration();
        only.setLocale(Locale.forLanguageTag(code));
        return only;
    }

    private Languages() {
    }
}
