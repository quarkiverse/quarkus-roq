package io.quarkiverse.roq.plugin.markdowntwin.deployment;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.jboss.logging.Logger;

import io.quarkiverse.roq.frontmatter.deployment.items.data.RoqFrontMatterExtraDataBuildItem;
import io.quarkiverse.roq.frontmatter.deployment.items.data.RoqFrontMatterPageTemplateBuildItem;
import io.quarkiverse.roq.frontmatter.deployment.items.data.RoqFrontMatterRootUrlBuildItem;
import io.quarkiverse.roq.frontmatter.deployment.items.data.RoqFrontMatterStaticFileBuildItem;
import io.quarkiverse.roq.frontmatter.deployment.items.data.RoqPageMarkdownBuildItem;
import io.quarkiverse.roq.frontmatter.deployment.items.scan.RoqMarkdownConverterBuildItem;
import io.quarkiverse.roq.frontmatter.deployment.items.scan.RoqMarkdownConverterBuildItem.MarkdownConversion;
import io.quarkiverse.roq.frontmatter.deployment.items.scan.RoqMarkdownConverterBuildItem.MarkdownConverter;
import io.quarkiverse.roq.frontmatter.runtime.RoqFrontMatterKeys;
import io.quarkiverse.roq.frontmatter.runtime.config.RoqSiteConfig;
import io.quarkiverse.roq.frontmatter.runtime.model.PageSource;
import io.quarkiverse.roq.frontmatter.runtime.utils.FuturePages;
import io.quarkiverse.roq.plugin.markdowntwin.runtime.RoqMarkdownTwinKeys;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

/**
 * Publishes a Markdown twin of every content page for AI agents (quarkiverse/quarkus-roq#1104), at
 * {@code <page-url>index.md} for a directory-style URL such as {@code /docs/basics/} and at {@code <page-url>.md} for a
 * URL with a file name; see {@link #twinPath(String)}.
 * <p>
 * The plugin decides which pages get a twin and where, and publishes it. The conversion itself belongs to the plugin
 * that owns the page's markup, which contributes it as a {@link RoqMarkdownConverterBuildItem}: the Markdown plugin
 * gives the Markdown source, the AsciiDoc plugins convert the AsciiDoc source with the pure-Java {@code asciidoc-java}
 * parser and its Markdown renderer. A markup without a converter, HTML for one, gets no twin.
 * <p>
 * Each page is converted once, into a {@link RoqPageMarkdownBuildItem} that any build step can consume; from it the
 * plugin produces the static file ({@link RoqFrontMatterStaticFileBuildItem}), which Roq both serves and writes to the
 * generated site. A page whose source cannot be converted gets no twin and a warning from its converter; the build never
 * fails because of a twin. A paginated listing page gets no twin, since its content is the pages it lists. A page
 * scheduled for later, which the hybrid plugin hides until its date, gets no twin either: twins are static files, so it
 * gets one at the first build after its date. Filtering is otherwise coarse: hidden and derived pages are not
 * distinguished from content pages.
 */
public class RoqPluginMarkdownTwinProcessor {

    private static final Logger LOG = Logger.getLogger(RoqPluginMarkdownTwinProcessor.class);
    private static final String FEATURE = "roq-plugin-markdown-twin";

    /**
     * What a cross reference to another page ends with in a twin: the twin of a directory-style URL, where the HTML
     * page ends with {@code /}.
     */
    static final String CROSS_REFERENCE_SUFFIX = "/index.md";

    /**
     * Where a site publishes its llms.txt, relative to the site root and its path prefix.
     */
    static final String LLMS_TXT_PATH = "llms.txt";

    @BuildStep
    FeatureBuildItem feature() {
        return new FeatureBuildItem(FEATURE);
    }

    /**
     * Converts each page that gets a twin, once, with the converter of its markup. With {@code enabled=false}, it
     * converts nothing, and the {@code include} and {@code exclude} patterns keep pages out before their conversion.
     */
    @BuildStep
    void convertPages(MarkdownTwinConfig twinConfig, RoqSiteConfig siteConfig, RoqFrontMatterRootUrlBuildItem rootUrl,
            List<RoqFrontMatterPageTemplateBuildItem> templates, List<RoqMarkdownConverterBuildItem> converters,
            BuildProducer<RoqPageMarkdownBuildItem> pages) {
        if (!twinConfig.enabled()) {
            return;
        }
        if (converters.isEmpty()) {
            LOG.warn("No Markdown converter is available: add the Markdown or an AsciiDoc plugin to publish twins");
            return;
        }
        final TwinScope scope = TwinScope.of(twinConfig);
        for (RoqFrontMatterPageTemplateBuildItem item : templates) {
            final PageSource source = item.source();
            // Only real content pages that render to HTML on this site; skip the site index and external links.
            if (!source.isTargetHtml() || source.isSiteIndex() || item.url().isExternal()) {
                continue;
            }
            // `mdtwin: false` opts the page out, and so does `no-index-all: true` unless the page also sets `mdtwin: true`.
            final boolean noIndexAll = RoqFrontMatterKeys.readBoolean(item.data(), RoqFrontMatterKeys.NO_INDEX_ALL, false);
            if (!RoqFrontMatterKeys.readBoolean(item.data(), RoqMarkdownTwinKeys.MDTWIN, !noIndexAll)) {
                continue;
            }
            // A twin is a static file, served whatever the date, so a page the hybrid plugin keeps for its date gets none.
            if (FuturePages.isFutureDateEnforced(siteConfig, item.raw().collection(), source.date())) {
                continue;
            }
            // A paginated page lists other pages; its source is a Qute loop, not content.
            final Object paginate = item.data().getValue(RoqFrontMatterKeys.PAGINATE);
            if (paginate != null && !Boolean.FALSE.equals(RoqFrontMatterKeys.parseBoolean(paginate))) {
                LOG.debugf("Markdown twin: %s is a paginated listing, no twin", source.path());
                continue;
            }
            // Configured include/exclude patterns, so a large archived tree can be kept out of the build.
            if (!scope.includes(item.url().resourcePath())) {
                continue;
            }
            final String twinPath = twinPath(item.url().resourcePath());
            if (twinPath == null) {
                continue;
            }
            final Optional<MarkdownConverter> converter = RoqMarkdownConverterBuildItem.find(converters, source.markup());
            if (converter.isEmpty()) {
                // html and anything else: no source to convert.
                LOG.debugf("Markdown twin: %s has markup %s, no twin", source.path(), source.markup());
                continue;
            }
            final String siteDirPath = source.file().siteDirPath();
            final Path siteDir = siteDirPath == null || siteDirPath.isBlank() ? null : Path.of(siteDirPath);
            final Optional<String> markdown = converter.get().convert(new MarkdownConversion(
                    Path.of(source.file().absolutePath()), item.raw().generatedTemplate(), siteDir,
                    rootUrl == null ? null : rootUrl.rootUrl(), item.url(), item.data(), CROSS_REFERENCE_SUFFIX));
            if (markdown.isEmpty()) {
                continue;
            }
            if (markdown.get().isBlank()) {
                LOG.warnf("Markdown twin: %s is empty, skipping", source.path());
                continue;
            }
            pages.produce(new RoqPageMarkdownBuildItem(item, twinPath, markdown.get()));
            LOG.debugf("Markdown twin: /%s (from %s)", twinPath, source.markup());
        }
    }

    /**
     * Publishes each converted page as a static file, which Roq serves and writes to the generated site.
     * <p>
     * On a site that has an {@code llms.txt} page, the file ends with a link to it, unless {@code llms-txt-link=false}:
     * a twin has no navigation, so the link is how an agent that reads a twin finds the other pages. The link is added
     * here and not to the {@link RoqPageMarkdownBuildItem}, which stays the content of the page for the build steps that
     * read it.
     */
    @BuildStep
    void publishTwins(MarkdownTwinConfig twinConfig, RoqSiteConfig siteConfig,
            List<RoqFrontMatterPageTemplateBuildItem> templates, List<RoqPageMarkdownBuildItem> pages,
            BuildProducer<RoqFrontMatterStaticFileBuildItem> staticFiles) {
        final String llmsTxtUrl = twinConfig.llmsTxtLink()
                ? llmsTxtUrl(templates, siteConfig == null ? "" : siteConfig.pathPrefixOrEmpty())
                : null;
        for (RoqPageMarkdownBuildItem page : pages) {
            final String markdown = llmsTxtUrl == null ? page.markdown() : withLlmsTxtLink(page.markdown(), llmsTxtUrl);
            staticFiles.produce(new RoqFrontMatterStaticFileBuildItem(page.path(),
                    markdown.getBytes(StandardCharsets.UTF_8)));
        }
        LOG.infof("Generated %d Markdown twins", pages.size());
    }

    /**
     * The URL of the site's {@code llms.txt} page, or null when the site has none. The page is the one at
     * {@code llms.txt} under the site's path prefix, such as {@code content/llms.txt}; an {@code llms.txt} that is not a
     * page, in {@code public/} for one, is not seen. The URL is absolute when {@code site.url} is set, and starts at the
     * root path otherwise.
     */
    static String llmsTxtUrl(List<RoqFrontMatterPageTemplateBuildItem> templates, String pathPrefix) {
        final String prefix = pathPrefix == null ? "" : pathPrefix.replaceAll("^/+|/+$", "");
        final String llmsTxtPath = prefix.isEmpty() ? LLMS_TXT_PATH : prefix + "/" + LLMS_TXT_PATH;
        for (RoqFrontMatterPageTemplateBuildItem item : templates) {
            final String resourcePath = item.url().resourcePath();
            if (resourcePath != null && llmsTxtPath.equals(resourcePath.replaceFirst("^/+", ""))) {
                return item.url().absolute();
            }
        }
        return null;
    }

    /**
     * The twin followed by a thematic break and the line that links to {@code llms.txt}. The blank line before the break
     * keeps Markdown from reading the last line of the page as a heading.
     */
    static String withLlmsTxtLink(String markdown, String llmsTxtUrl) {
        return markdown.stripTrailing() + "\n\n---\n\nFor the list of all pages on this site, see [llms.txt]("
                + llmsTxtUrl + ").\n";
    }

    /**
     * Gives each page that got a twin the data that advertises it, so a page whose twin was not generated never
     * advertises one. With {@code enabled=false} no page gets a twin, so none gets the data either.
     */
    @BuildStep
    void advertiseTwins(RoqFrontMatterRootUrlBuildItem rootUrl, List<RoqPageMarkdownBuildItem> pages,
            BuildProducer<RoqFrontMatterExtraDataBuildItem> extraData) {
        for (RoqPageMarkdownBuildItem page : pages) {
            extraData.produce(new RoqFrontMatterExtraDataBuildItem(page.page().source().id(),
                    twinData(rootUrl.rootUrl().resolve(page.path()).absolute())));
        }
    }

    /**
     * Where a page's twin lives, relative to the site root, or null for the site root itself.
     * <p>
     * A directory-style URL such as {@code docs/basics/} gets {@code docs/basics/index.md}: the llms.txt convention for a
     * URL without a file name, which Cloudflare's docs, with the same URL shape, follow too. A URL with a file name such
     * as {@code 404.html} gets {@code 404.html.md}. Keeping the twin inside the page's directory also stops hosts that
     * resolve an extensionless request to a sibling file, surge.sh for one, from answering {@code /docs/basics} with the
     * twin instead of the page.
     */
    String twinPath(String resourcePath) {
        if (resourcePath == null || resourcePath.isBlank() || "/".equals(resourcePath)) {
            return null;
        }
        return resourcePath.endsWith("/") ? resourcePath + "index.md" : resourcePath + ".md";
    }

    /**
     * The data a page with a twin gets: {@code markdownTwin}, the twin's URL, and the {@code seoAlternates} entry the
     * seo tag renders as {@code <link rel="alternate" type="text/markdown">}.
     */
    private JsonObject twinData(String twinUrl) {
        return new JsonObject()
                .put(RoqMarkdownTwinKeys.MARKDOWN_TWIN, twinUrl)
                .put(RoqFrontMatterKeys.SEO_ALTERNATES, new JsonArray()
                        .add(new JsonObject().put("type", "text/markdown").put("href", twinUrl)));
    }
}
