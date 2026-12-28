package app.suishouyi;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The 35 languages PuriPuly offers. {@link #name} is what its prompts call them. */
final class Languages {
    /** Lets the model tell the language of the text. */
    static final String AUTO = "auto";
    /** As a target: send the text as typed. */
    static final String ORIGINAL = "";

    static final class Language {
        final String code;
        final String name;
        final String chinese;
        final String own;

        Language(String code, String name, String chinese, String own) {
            this.code = code;
            this.name = name;
            this.chinese = chinese;
            this.own = own;
        }
    }

    /** In the order of the picker. */
    static final List<Language> ALL = new ArrayList<>();

    private static void add(String code, String name, String chinese, String own) {
        ALL.add(new Language(code, name, chinese, own));
    }

    static {
        add("en", "English", "英语", "English");
        add("ja", "Japanese", "日语", "日本語");
        add("ko", "Korean", "韩语", "한국어");
        add("zh-CN", "Chinese (Simplified)", "简体中文", "简体中文");
        add("zh-TW", "Chinese (Traditional)", "繁体中文", "繁體中文");
        add("ru", "Russian", "俄语", "Русский");
        add("es", "Spanish", "西班牙语", "Español");
        add("fr", "French", "法语", "Français");
        add("de", "German", "德语", "Deutsch");
        add("pt", "Portuguese", "葡萄牙语", "Português");
        add("it", "Italian", "意大利语", "Italiano");
        add("th", "Thai", "泰语", "ไทย");
        add("vi", "Vietnamese", "越南语", "Tiếng Việt");
        add("id", "Indonesian", "印尼语", "Bahasa Indonesia");
        add("ms", "Malay", "马来语", "Bahasa Melayu");
        add("ar", "Arabic", "阿拉伯语", "العربية");
        add("hi", "Hindi", "印地语", "हिन्दी");
        add("tr", "Turkish", "土耳其语", "Türkçe");
        add("pl", "Polish", "波兰语", "Polski");
        add("nl", "Dutch", "荷兰语", "Nederlands");
        add("sv", "Swedish", "瑞典语", "Svenska");
        add("no", "Norwegian", "挪威语", "Norsk");
        add("da", "Danish", "丹麦语", "Dansk");
        add("fi", "Finnish", "芬兰语", "Suomi");
        add("uk", "Ukrainian", "乌克兰语", "Українська");
        add("cs", "Czech", "捷克语", "Čeština");
        add("sk", "Slovak", "斯洛伐克语", "Slovenčina");
        add("hu", "Hungarian", "匈牙利语", "Magyar");
        add("ro", "Romanian", "罗马尼亚语", "Română");
        add("bg", "Bulgarian", "保加利亚语", "Български");
        add("el", "Greek", "希腊语", "Ελληνικά");
        add("ca", "Catalan", "加泰罗尼亚语", "Català");
        add("et", "Estonian", "爱沙尼亚语", "Eesti");
        add("lv", "Latvian", "拉脱维亚语", "Latviešu");
        add("lt", "Lithuanian", "立陶宛语", "Lietuvių");
    }

    static Language find(String code) {
        for (Language language : ALL) if (language.code.equals(code)) return language;
        String base = code.split("-", 2)[0].toLowerCase(Locale.ROOT);
        for (Language language : ALL) if (language.code.equals(base)) return language;
        return null;
    }

    static String name(String code) {
        Language language = find(code);
        return language == null ? "English" : language.name;
    }

    static String chinese(String code) {
        if (code.equals(ORIGINAL)) return "原文";
        if (code.equals(AUTO)) return "自动识别";
        Language language = find(code);
        return language == null ? code : language.chinese;
    }

    private Languages() {
    }
}
