package io.quarkiverse.roq.frontmatter.runtime.model;

import java.util.Locale;

import jakarta.enterprise.inject.Vetoed;

import io.quarkus.qute.TemplateData;

/**
 * Another language variant of the same article.
 *
 * @param lang the language code of the variant (e.g. {@code en})
 * @param flag the flag emoji of the language (e.g. 🇬🇧), empty when the language is not in the catalogue
 * @param label the display name of the language (e.g. "English", "Français")
 * @param url the url of the variant
 */
@TemplateData
@Vetoed
public record Translation(String lang, String flag, String label, RoqUrl url) {

    public Translation(String lang, String flag, RoqUrl url) {
        this(lang, flag, resolveLabel(lang), url);
    }

    public static String resolveLabel(String lang) {
        if (lang == null || lang.isBlank()) {
            return "";
        }
        return Language.fromCode(lang)
                .map(Language::label)
                .orElseGet(() -> {
                    Locale locale = Locale.forLanguageTag(lang);
                    String display = locale.getDisplayLanguage(locale);
                    return (display != null && !display.isBlank())
                            ? display.substring(0, 1).toUpperCase(Locale.ROOT) + display.substring(1)
                            : lang;
                });
    }
}
