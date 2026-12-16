package io.quarkiverse.roq.frontmatter.runtime.model;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The built-in language catalogue: ISO 639-1 two-letter codes with a flag emoji and native display label.
 * <p>
 * A content file {@code index.<code>.<html-ext>} is a translation when {@code <code>} is in this catalogue and is not
 * {@code site.default-locale}.
 */
public enum Language {

    EN("en", "🇬🇧", "English"),
    FR("fr", "🇫🇷", "Français"),
    DE("de", "🇩🇪", "Deutsch"),
    ES("es", "🇪🇸", "Español"),
    IT("it", "🇮🇹", "Italiano"),
    PT("pt", "🇵🇹", "Português"),
    NL("nl", "🇳🇱", "Nederlands"),
    SV("sv", "🇸🇪", "Svenska"),
    DA("da", "🇩🇰", "Dansk"),
    NO("no", "🇳🇴", "Norsk"),
    FI("fi", "🇫🇮", "Suomi"),
    PL("pl", "🇵🇱", "Polski"),
    CS("cs", "🇨🇿", "Čeština"),
    RU("ru", "🇷🇺", "Русский"),
    UK("uk", "🇺🇦", "Українська"),
    EL("el", "🇬🇷", "Ελληνικά"),
    TR("tr", "🇹🇷", "Türkçe"),
    AR("ar", "🇸🇦", "العربية"),
    HE("he", "🇮🇱", "עברית"),
    HI("hi", "🇮🇳", "हिन्दी"),
    JA("ja", "🇯🇵", "日本語"),
    KO("ko", "🇰🇷", "한국어"),
    ZH("zh", "🇨🇳", "中文");

    private static final Set<String> CODES = Arrays.stream(values()).map(Language::code)
            .collect(Collectors.toUnmodifiableSet());

    private final String code;
    private final String flag;
    private final String label;

    Language(String code, String flag, String label) {
        this.code = code;
        this.flag = flag;
        this.label = label;
    }

    /**
     * @return the ISO 639-1 code, e.g. {@code fr}
     */
    public String code() {
        return code;
    }

    /**
     * @return the flag emoji, e.g. 🇫🇷
     */
    public String flag() {
        return flag;
    }

    /**
     * @return the native language label, e.g. {@code Français}
     */
    public String label() {
        return label;
    }

    /**
     * @param code the language code, matched exactly (no trimming, no case folding)
     * @return the language, or empty when the code is null or not in the catalogue
     */
    public static Optional<Language> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (Language language : values()) {
            if (language.code.equals(code)) {
                return Optional.of(language);
            }
        }
        return Optional.empty();
    }

    /**
     * @return all the catalogue codes
     */
    public static Set<String> codes() {
        return CODES;
    }
}
