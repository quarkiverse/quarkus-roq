package io.quarkiverse.roq.frontmatter.runtime;

import java.util.Map;

/**
 * Standard frontmatter YAML keys recognized by Roq FrontMatter.
 * <p>
 * These are the keys that can appear between {@code ---} delimiters
 * in content files ({@code .md}, {@code .html}, {@code .adoc}) and layout templates.
 * <p>
 * Plugins can define their own key interfaces following the same pattern.
 */
public interface RoqFrontMatterKeys {

    // ── Page metadata ───────────────────────────────────────────────────

    /**
     * Page title — e.g. {@code title: "My First Post"}
     * <br>
     * ▸ Scope: site / page / document
     * <br>
     * ▸ Access: {@code site.title()} · {@code page.title()}
     */
    String TITLE = "title";

    /**
     * Page description for SEO — e.g. {@code description: "A guide to Roq"}
     * <br>
     * ▸ Scope: site / page / document
     * <br>
     * ▸ Access: {@code site.description()} · {@code page.description()}
     */
    String DESCRIPTION = "description";

    /**
     * Publish date — e.g. {@code date: 2024-08-29 13:32:20 +0200}
     * <br>
     * ▸ Scope: page / document
     * <br>
     * ▸ Access: {@code page.date()}
     */
    String DATE = "date";

    /**
     * Last modified date — e.g. {@code last-modified-at: 2024-09-15 10:00:00 +0200} (used by sitemap plugin)
     * <br>
     * ▸ Scope: page / document
     * <br>
     * ▸ Access: {@code page.data.getString("last-modified-at")}
     */
    String LAST_MODIFIED_AT = "last-modified-at";

    /**
     * Draft marker — e.g. {@code draft: true} (hidden unless site.draft=true)
     * <br>
     * ▸ Scope: page / document
     * <br>
     * ▸ Access: {@code page.draft()}
     */
    String DRAFT = "draft";

    /**
     * Tags list, can be comma separated string — e.g. {@code tags: [blogging, quarkus]}
     * <br>
     * ▸ Scope: document
     * <br>
     * ▸ Access: {@code page.data.get("tags")}
     */
    String TAGS = "tags";

    /**
     * Author identifier — e.g. {@code author: ia3andy}
     * <br>
     * ▸ Scope: page / document
     * <br>
     * ▸ Access: {@code page.data.getString("author")}
     */
    String AUTHOR = "author";

    /**
     * Language/locale — e.g. {@code lang: fr}. Drives the rendered {@code <html lang="...">} attribute and the
     * {@code og:locale} SEO meta tag. Resolution order: page {@code lang} → site {@code lang} (from the index
     * page frontmatter) → {@code site.default-locale} → the JVM default locale.
     * <br>
     * ▸ Scope: site / page / document
     * <br>
     * ▸ Access: {@code page.data.getString("lang")} · {@code site.data.getString("lang")} · {@code page.lang()}
     */
    String LANG = "lang";

    /**
     * Other language variants of a multilingual article, computed at build time (not set in frontmatter).
     * A JSON array of {@code {"lang": "...", "flag": "...", "url": "..."}} where {@code url} is the resource path from the site
     * root.
     * <br>
     * ▸ Scope: page / document (only when the article has translations)
     * <br>
     * ▸ Access: {@code page.translations}
     */
    String TRANSLATIONS = "translations";

    /**
     * Names the translation group of a page. Pages sharing the value form one group: the default-language page and its
     * translations. Set it in frontmatter, or leave it out and let an {@code index.<lang>.<ext>} file join its folder.
     * Translations are pages of their own: they appear in the sitemap and the search index. Only default variants are
     * collection members.
     * <br>
     * ▸ Scope: page
     */
    String TRANSLATION_OF = "translation-of";

    /**
     * Custom URL slug — e.g. {@code slug: my-custom-slug} (overrides auto-generated slug from title)
     * <br>
     * ▸ Scope: page / document
     * <br>
     * ▸ Access: {@code page.data.getString("slug")}
     */
    String SLUG = "slug";

    // ── Layout ──────────────────────────────────────────────────────────

    /**
     * Layout template — e.g. {@code layout: main} (resolves local first, theme fallback)
     * <br>
     * ▸ Scope: page / document
     * <br>
     * ▸ Access: {@code page.data.getString("layout")}
     */
    String LAYOUT = "layout";

    /**
     * Explicit theme layout — e.g. {@code theme-layout: main} (targets theme layout directly)
     * <br>
     * ▸ Scope: page / document
     * <br>
     * ▸ Access: {@code page.data.getString("theme-layout")}
     */
    String THEME_LAYOUT = "theme-layout";

    // ── Images ──────────────────────────────────────────────────────────

    /**
     * Page image — e.g. {@code image: photo.jpg} (URL, public/images/ filename, or attached file)
     * <br>
     * ▸ Scope: site / page / document
     * <br>
     * ▸ Access: {@code site.image()} · {@code page.image()}
     */
    String IMAGE = "image";

    /**
     * Alternative image key — e.g. {@code img: photo.jpg}
     * <br>
     * ▸ Scope: site / page / document
     * <br>
     * ▸ Access: {@code site.image()} · {@code page.image()}
     */
    String IMG = "img";

    /**
     * Alternative image key — e.g. {@code picture: photo.jpg}
     * <br>
     * ▸ Scope: site / page / document
     * <br>
     * ▸ Access: {@code site.image()} · {@code page.image()}
     */
    String PICTURE = "picture";

    // ── Routing ─────────────────────────────────────────────────────────

    /**
     * Custom URL pattern — e.g. {@code link: /:collection/:slug/}
     * <br>
     * ▸ Scope: page / document
     * <br>
     * ▸ Access: {@code page.data.getString("link")}
     */
    String LINK = "link";

    /**
     * Pagination config — e.g. {@code paginate: posts} or {@code paginate: {collection: posts, size: 10}}
     * <br>
     * ▸ Scope: page (layout)
     * <br>
     * ▸ Access: {@code page.data.get("paginate")}
     */
    String PAGINATE = "paginate";

    // ── Content rendering ───────────────────────────────────────────────

    /**
     * Escape Qute expressions — e.g. {@code escape: true} (wraps content in escape delimiters)
     * <br>
     * ▸ Scope: page / document
     * <br>
     * ▸ Access: {@code page.data.getBoolean("escape")}
     */
    String ESCAPE = "escape";

    /**
     * Enable/disable Qute processing — e.g. {@code qute: false} (reversed alias for {@code escape: true})
     * <br>
     * ▸ Scope: page / document
     * <br>
     * ▸ Access: {@code page.data.getBoolean("qute")}
     */
    String QUTE = "qute";

    // ── Document classes ────────────────────────────────────────────────

    /**
     * CSS class for the {@code <html>} tag — e.g. {@code html-class: dark}
     * <br>
     * ▸ Scope: page (layout)
     * <br>
     * ▸ Access: {@code page.data.getString("html-class")}
     */
    String HTML_CLASS = "html-class";

    /**
     * CSS class for the {@code <body>} tag — e.g. {@code body-class: page-not-found}
     * <br>
     * ▸ Scope: page (layout)
     * <br>
     * ▸ Access: {@code page.data.getString("body-class")}
     */
    String BODY_CLASS = "body-class";

    // ── SEO ─────────────────────────────────────────────────────────────

    /**
     * Alternate versions of the page, which the seo tag renders as {@code <link rel="alternate">} — a list of entries
     * with an {@code href} and an optional {@code type}, or {@code seoAlternates: false} for none. The markdown-twin
     * plugin fills it.
     * <br>
     * ▸ Scope: page / document
     * <br>
     * ▸ Access: {@code page.data.seoAlternates}
     */
    String SEO_ALTERNATES = "seoAlternates";

    // ── Indexation ──────────────────────────────────────────────────────

    /**
     * Exclude from all indexes at once — e.g. {@code no-index-all: true} (default: false).
     * Skips the page in the sitemap, llms.txt, the search index and any other indexation plugin, and defaults
     * {@code robots} to {@code noindex}. A plugin key ({@code sitemap}, {@code llmstxt}, {@code search}, ...) set on the
     * page wins over it.
     * <br>
     * ▸ Scope: page / document
     * <br>
     * ▸ Access: {@code page.noIndexAll()}
     */
    String NO_INDEX_ALL = "no-index-all";

    /**
     * Include/exclude from llms.txt and llms-full.txt — e.g. {@code llmstxt: false} (default: true, or false when
     * {@code no-index-all: true})
     * <br>
     * ▸ Scope: page / document
     * <br>
     * ▸ Access: {@code page.data.getBoolean("llmstxt")}
     */
    String LLMSTXT = "llmstxt";

    /**
     * Deprecated camelCase aliases, normalized to their hyphenated counterpart when assembling
     * a template's FrontMatter.
     */
    Map<String, String> DEPRECATED_ALIASES = Map.of(
            "htmlClass", HTML_CLASS,
            "bodyClass", BODY_CLASS);
}
