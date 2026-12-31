package io.quarkiverse.roq.plugin.asciidoc.common.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkiverse.roq.frontmatter.deployment.items.scan.RoqMarkdownConverterBuildItem.MarkdownConversion;
import io.quarkiverse.roq.frontmatter.runtime.model.RootUrl;
import io.quarkiverse.roq.frontmatter.runtime.model.RoqUrl;
import io.quarkiverse.roq.plugin.asciidoc.common.deployment.AsciidocMarkdownConverter.Includes;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;
import io.vertx.core.json.JsonObject;

/**
 * Unit tests for the converter: what the plugin adds around Yupiik's {@code GithubFlavoredMarkdownRenderer} (includes,
 * site attributes, fallback title, links between pages, callouts the parser rejects, failures) and what it reads from
 * the site and the page (the typed {@code quarkus.asciidoc} configuration, the page URL, the front matter). Plain JUnit,
 * no Quarkus.
 */
class AsciidocMarkdownConverterTest {

    @TempDir
    Path tmp;

    private final AsciidocMarkdownConverter converter = new AsciidocMarkdownConverter(Map.of(), Includes.SITE);

    private String convert(String asciidoc, Map<String, String> pageAttributes, String fallbackTitle) throws IOException {
        final Path page = tmp.resolve("page.adoc");
        Files.writeString(page, asciidoc);
        final Optional<String> result = converter.convert(page, tmp, pageAttributes, Map.of(), fallbackTitle);
        assertThat(result).isPresent();
        return result.get();
    }

    @Test
    void fallbackTitleWhenTheSourceHasNoTitleLine() throws IOException {
        assertThat(convert("Just a paragraph.", Map.of(), "From Front Matter"))
                .isEqualTo("# From Front Matter\n\nJust a paragraph.\n");
        assertThat(convert("= Own Title\n\nJust a paragraph.", Map.of(), "From Front Matter"))
                .isEqualTo("# Own Title\n\nJust a paragraph.\n");
    }

    @Test
    void noTableOfContentsWhateverTheTocAttribute() throws IOException {
        final String expected = "# Doc\n\nIntro.\n\n## First\n\nText.\n\n## Second\n\nMore.\n";
        for (String toc : List.of(":toc:", ":toc: preamble", ":toc: left")) {
            assertThat(convert("= Doc\n" + toc + "\n\nIntro.\n\n== First\n\nText.\n\n== Second\n\nMore.\n", Map.of(), null))
                    .as(toc)
                    .isEqualTo(expected);
        }
        assertThat(convert("= Doc\n:toc: macro\n\nIntro.\n\ntoc::[]\n\n== First\n\nText.\n\n== Second\n\nMore.\n", Map.of(),
                null))
                .isEqualTo(expected);
        assertThat(new AsciidocMarkdownConverter(Map.of("toc", "preamble"), Includes.SITE)
                .convert(tmp.resolve("page.adoc"), tmp, Map.of(), Map.of(), null))
                .hasValue(expected);
    }

    @Test
    void frontMatterAttributesWinOverSiteAttributesWhichWinOverComputedOnes() throws IOException {
        final Path page = tmp.resolve("page.adoc");
        Files.writeString(page, "= Doc\n\n{a} {b} {c}\n");
        assertThat(new AsciidocMarkdownConverter(Map.of("a", "site", "b", "site"), Includes.SITE).convert(page, tmp,
                Map.of("a", "computed", "b", "computed", "c", "computed"), Map.of("a", "page"), null))
                .hasValue("# Doc\n\npage site computed\n");
    }

    @Test
    void frontMatterAttributeNamesFollowAsciidoctorApiAttributes() throws IOException {
        final Path page = tmp.resolve("page.adoc");
        Files.writeString(page, "= Doc\n\n{a} {b} {c} {d}\n");
        final Map<String, String> frontMatter = new LinkedHashMap<>();
        frontMatter.put("A", "upper");
        frontMatter.put("b!", "");
        frontMatter.put("!c", "");
        frontMatter.put("d@", "soft");
        assertThat(new AsciidocMarkdownConverter(Map.of("b", "site", "c", "site"), Includes.SITE)
                .convert(page, tmp, Map.of(), frontMatter, null))
                .hasValue("# Doc\n\nupper {b} {c} soft\n");
    }

    @Test
    void aTwinKeepsItsHeadingWhateverNoheaderSays() throws IOException {
        final Path page = tmp.resolve("page.adoc");
        Files.writeString(page, "= Doc\n\nText.\n");
        assertThat(new AsciidocMarkdownConverter(Map.of("noheader", ""), Includes.SITE)
                .convert(page, tmp, Map.of(), Map.of("noheader", "true"), null))
                .hasValue("# Doc\n\nText.\n");
    }

    @Test
    void crossReferencesPointAtSiblingTwins() throws IOException {
        final String md = convert("""
                = Doc

                [#pages]
                == Pages

                See xref:advanced.adoc#editor[the editor], <<pages,the pages section>> and <<pages>>.
                """, Map.of(), null);
        assertThat(md).contains("[the editor](../advanced/index.md#editor)");
        assertThat(md).contains("[the pages section](#pages)");
        assertThat(md).contains("[Pages](#pages)");
    }

    @Test
    void imagesUseImagesDir() throws IOException {
        final String md = convert("""
                = Doc
                :imagesdir: {site-path}images/docs

                image::layouts.webp[Roq layouts]

                Inline image:icon.svg[] here.
                """, Map.of("site-path", "/"), null);
        assertThat(md).contains("![Roq layouts](/images/docs/layouts.webp)");
        assertThat(md).contains("![icon](/images/docs/icon.svg)");
    }

    @Test
    void attributesResolveOrStayLiteral() throws IOException {
        final String md = convert("""
                = Doc
                :product: Roq

                {product} lives at {site-url}; {missing} stays and so does {page.title}.
                """, Map.of("site-url", "https://roq.dev"), null);
        assertThat(md).contains("Roq lives at <https://roq.dev>; {missing} stays and so does {page.title}.");
    }

    @Test
    void sourceBlockCalloutsKeepTheirMarkers() throws IOException {
        final String md = convert("""
                .A title
                [source,yaml]
                ----
                site:
                  title: Roq <1>
                  url: https://roq.dev <2>
                ----
                <1> The site title.
                <2> The site URL.
                """, Map.of(), null);
        assertThat(md).contains("**A title**\n\n```yaml\n");
        assertThat(md).contains("title: Roq <1>\n");
        assertThat(md).contains("url: https://roq.dev <2>\n```\n\n1. The site title.\n2. The site URL.\n");
    }

    @Test
    void unknownMacroIsWrittenAsText() throws IOException {
        assertThat(convert("Add io.quarkus:quarkus-arc[optional] to the build.", Map.of(), null))
                .isEqualTo("Add io.quarkus:quarkus-arc[optional] to the build.\n");
    }

    @Test
    void siteThatMakesUnknownMacrosFailGetsNoTwin() throws IOException {
        final Path page = tmp.resolve("gav.adoc");
        Files.writeString(page, "Add io.quarkus:quarkus-arc[optional] to the build.");
        assertThat(new AsciidocMarkdownConverter(Map.of("yupiik-renderer-githubflavoredmarkdown-unknownMacro", "fail"),
                Includes.SITE).convert(page, tmp, Map.of(), Map.of(), null)).isEmpty();
    }

    @Test
    void converterResolvesIncludesLikeTheBlog() throws IOException {
        final Path includes = Files.createDirectories(tmp.resolve("includes"));
        final Path docs = Files.createDirectories(tmp.resolve("content/docs"));
        Files.writeString(includes.resolve("attributes.adoc"), """
                :notitle:
                :imagesdir: {site-path}images/docs
                """);
        Files.writeString(includes.resolve("edit-contrib.adoc"),
                """
                        NOTE: If you find an issue, link:https://github.com/x/edit/main/blog/content/docs/{doc-name}.adoc[edit this document].
                        """);
        Files.writeString(includes.resolve("directory-structure.adoc"), """
                == Directory Structure

                [source,yaml]
                ----
                content: pages <1>
                ----
                <1> The pages.
                """);
        final Path page = docs.resolve("basics.adoc");
        Files.writeString(page, """
                ---
                layout: doc
                ---
                = Roq the basics
                include::../../includes/attributes.adoc[]
                :doc-name: basics

                include::../../includes/edit-contrib.adoc[]

                By default, your site files live in the project root.

                include::../../includes/directory-structure.adoc[]
                """);

        final Optional<String> result = converter.convert(page, tmp, Map.of("site-path", "/"), Map.of(), null);

        assertThat(result).isPresent();
        final String md = result.get();
        assertThat(md).startsWith("# Roq the basics\n\n");
        assertThat(md).contains("> [!NOTE]");
        assertThat(md).contains("[edit this document](https://github.com/x/edit/main/blog/content/docs/basics.adoc)");
        assertThat(md).contains("## Directory Structure\n\n```yaml\ncontent: pages <1>\n```\n\n1. The pages.\n");
        assertThat(md).doesNotContain("include::").doesNotContain(":imagesdir:").doesNotContain("{doc-name}")
                .doesNotContain("layout: doc");
    }

    @Test
    void calloutsTheParserRejectsKeepTheTwin() throws IOException {
        // Asciidoctor accepts a callout list that does not match the markers one to one, with a warning; the parser
        // fails on it unless `callout-mismatch` is `ignore`, which the converter sets so the page keeps its twin.
        final Path page = tmp.resolve("callouts.adoc");
        Files.writeString(page, """
                = Callouts

                [source,java]
                ----
                first(); <1>
                second(); <2>
                ----
                <1> Only the first marker has an item.

                After the block.
                """);
        final Optional<String> result = converter.convert(page, tmp, Map.of(), Map.of(), null);
        assertThat(result).isPresent();
        assertThat(result.get()).contains("```java\nfirst(); <1>\nsecond();\n```\n\n1. Only the first marker has an item.\n")
                .contains("After the block.");
        assertThat(new AsciidocMarkdownConverter(Map.of("callout-mismatch", "fail"), Includes.SITE)
                .convert(page, tmp, Map.of(), Map.of(), null)).isEmpty();
    }

    @Test
    void converterSurvivesAMissingInclude() throws IOException {
        final Path page = tmp.resolve("missing.adoc");
        Files.writeString(page, """
                = Missing include

                include::nowhere.adoc[]

                Still here.
                """);
        final Optional<String> result = converter.convert(page, tmp, Map.of(), Map.of(), null);
        assertThat(result).isPresent();
        assertThat(result.get()).contains("# Missing include").contains("Still here.");
    }

    @Test
    void includeOutsideTheSiteIsSkippedUnlessUnsafe() throws IOException {
        // The AsciidoctorJ plugin refuses such an include in SAFE mode, the default, so the twin must not show what
        // the page does not.
        final Path site = Files.createDirectories(tmp.resolve("site"));
        final Path secret = tmp.resolve("secret.adoc");
        Files.writeString(secret, "The secret.\n");
        final Path page = site.resolve("page.adoc");
        Files.writeString(page, "= Page\n\ninclude::../secret.adoc[]\n\nStill here.\n");

        assertThat(converter.convert(page, site, Map.of(), Map.of(), null))
                .hasValueSatisfying(md -> assertThat(md).doesNotContain("The secret.").contains("Still here."));
        assertThat(new AsciidocMarkdownConverter(Map.of(), Includes.ANY).convert(page, site, Map.of(), Map.of(), null))
                .hasValueSatisfying(md -> assertThat(md).contains("The secret.").contains("Still here."));
        // SECURE mode refuses every include, inside the site too.
        Files.writeString(site.resolve("inside.adoc"), "Inside.\n");
        Files.writeString(page, "= Page\n\ninclude::inside.adoc[]\n\nStill here.\n");
        assertThat(converter.convert(page, site, Map.of(), Map.of(), null))
                .hasValueSatisfying(md -> assertThat(md).contains("Inside."));
        assertThat(new AsciidocMarkdownConverter(Map.of(), Includes.NONE).convert(page, site, Map.of(), Map.of(), null))
                .hasValueSatisfying(md -> assertThat(md).doesNotContain("Inside.").contains("Still here."));
    }

    @Test
    void configuredAttributesWinOverThePageAttributes() throws IOException {
        // As on the HTML page, where the AsciidoctorJ plugin applies quarkus.asciidoc.attributes.* last.
        final Path page = tmp.resolve("page.adoc");
        Files.writeString(page, "Site: {site-url}, name: {docname}.\n");
        assertThat(new AsciidocMarkdownConverter(Map.of("site-url", "https://configured.example"), Includes.SITE)
                .convert(page, tmp, Map.of("site-url", "https://page.example", "docname", "page"), Map.of(), null))
                .hasValue("Site: <https://configured.example>, name: page.\n");
    }

    @Test
    void converterReturnsEmptyForAMissingFile() {
        assertThat(converter.convert(tmp.resolve("absent.adoc"), tmp, Map.of(), Map.of(), null)).isEmpty();
    }

    @Test
    void converterSurvivesAnAttributeThatReferencesItself() throws IOException {
        // Older parsers overflowed the stack on a value naming its own attribute; whatever the parser does with such a
        // page, the converter must not take the build down with it.
        final Path page = tmp.resolve("self-reference.adoc");
        Files.writeString(page, """
                = Self reference
                :a: {a}

                See {a} here.
                """);
        assertThatCode(() -> converter.convert(page, tmp, Map.of(), Map.of(), null)).doesNotThrowAnyException();
    }

    @Test
    void aSiteUnsetMarkerUnsetsThePageAttribute() throws IOException {
        final Path page = tmp.resolve("page.adoc");
        Files.writeString(page, "Value: {a}.\n");
        // The site sets a, the page attributes set a too: the site wins, as on the rendered page.
        assertThat(new AsciidocMarkdownConverter(Map.of("a", "site"), Includes.SITE)
                .convert(page, tmp, Map.of("a", "page"), Map.of(), null)).hasValue("Value: site.\n");
        // quarkus.asciidoc.attributes."!a"=true unsets a for the page, so the Markdown leaves the reference unresolved too.
        assertThat(new AsciidocMarkdownConverter(Map.of("!a", ""), Includes.SITE)
                .convert(page, tmp, Map.of("a", "page"), Map.of(), null)).hasValue("Value: {a}.\n");
    }

    @Test
    void anIncludeOnlyOnTheClasspathIsFoundUnderItsSiteRelativePath() throws IOException {
        // src/test/resources/includes/from-classpath.adoc exists on the test classpath, not under the site directory.
        final Path docs = Files.createDirectories(tmp.resolve("docs"));
        final Path page = docs.resolve("page.adoc");
        Files.writeString(page, "Before.\n\ninclude::../includes/from-classpath.adoc[]\n\nAfter.\n");
        assertThat(converter.convert(page, tmp, Map.of(), Map.of(), null))
                .hasValue("Before.\n\nShared text from the classpath.\n\nAfter.\n");
        // Without a site directory the path is absolute and no resource matches: the include is missing, not fatal.
        assertThat(converter.convert(page, null, Map.of(), Map.of(), null)).hasValue("Before.\n\nAfter.\n");
    }

    @Test
    void crossPageLinksPointAtTheOtherPagesMarkdown() throws IOException {
        final Path page = tmp.resolve("basics.adoc");
        Files.writeString(page, """
                xref:advanced.adoc[A] xref:./advanced.adoc[B] xref:guides/advanced.adoc[C] xref:/docs/advanced.adoc[D]
                """);
        // Without a page URL the links are relative, as the AsciidoctorJ plugin falls back to `../`.
        assertThat(converter.convert(page, tmp, Map.of(), Map.of(), null)).hasValue("[A](../advanced/index.md) "
                + "[B](../advanced/index.md) [C](../guides/advanced/index.md) [D](/docs/advanced/index.md)\n");
        // With the page URL /docs/basics/ the converter passes its parent path, so the links are site-absolute as on
        // the HTML page.
        assertThat(converter.convert(page, tmp, Map.of("relfileprefix", "/docs/"), Map.of(), null))
                .hasValue("[A](/docs/advanced/index.md) "
                        + "[B](/docs/advanced/index.md) [C](/docs/guides/advanced/index.md) [D](/docs/advanced/index.md)\n");
        // The consumer says what a reference ends with; the twin convention is the default.
        assertThat(converter.convert(page, tmp, Map.of("relfileprefix", "/docs/"), Map.of(), null, ".md"))
                .hasValue(
                        "[A](/docs/advanced.md) [B](/docs/advanced.md) [C](/docs/guides/advanced.md) [D](/docs/advanced.md)\n");
    }

    @Test
    void aConversionCarriesThePageUrlTheSiteUrlAndTheFrontMatterAttributes() throws IOException {
        final Path page = tmp.resolve("basics.adoc");
        Files.writeString(page, """
                ---
                title: Front matter title
                asciidoc-attributes:
                  release: 2.2
                ---
                Release {release} at {page-url} ({page-path}) of {site-url} ({site-path}), {docname}: xref:advanced.adoc[A].
                """);
        final RootUrl root = new RootUrl("https://example.org", "/");
        final JsonObject data = new JsonObject().put("title", "Front matter title")
                .put("asciidoc-attributes", new JsonObject().put("release", 2.2));
        assertThat(converter.convert(new MarkdownConversion(page, null, tmp, root, new RoqUrl(root, "docs/basics/"), data,
                "/index.md")))
                .hasValue("# Front matter title\n\nRelease 2.2 at <https://example.org/docs/basics/> (/docs/basics/) of "
                        + "<https://example.org/> (/), basics: [A](/docs/advanced/index.md).\n");
        // Without URLs the page attributes stay unset and the links relative.
        assertThat(converter.convert(new MarkdownConversion(page, null, tmp, null, null, new JsonObject(), null)))
                .hasValue("Release {release} at {page-url} ({page-path}) of {site-url} ({site-path}), basics: "
                        + "[A](../advanced/index.md).\n");
    }

    @Test
    void aConversionResolvesAnIncludeBelowSiteRootWhateverThePageDepth() throws IOException {
        // The file is outside content/, where a path relative to the page would have to count the page's depth.
        final Path examples = Files.createDirectories(tmp.resolve("public/examples"));
        Files.writeString(examples.resolve("script.txt"), "site-root-file-content\n");
        final Path page = Files.createDirectories(tmp.resolve("content/posts/2021/my-post")).resolve("index.adoc");
        Files.writeString(page, """
                Text.

                ----
                include::{site-root}/public/examples/script.txt[]
                ----
                """);
        assertThat(converter.convert(new MarkdownConversion(page, null, tmp, null, null, new JsonObject(), null)))
                .hasValueSatisfying(markdown -> assertThat(markdown).contains("site-root-file-content"));
        // Without a site directory the attribute stays unset, and the include finds no file.
        assertThat(converter.convert(new MarkdownConversion(page, null, null, null, null, new JsonObject(), null)))
                .hasValueSatisfying(markdown -> assertThat(markdown).startsWith("Text.")
                        .doesNotContain("site-root-file-content"));
    }

    @Test
    void aConversionWithoutASourceFileGivesNoMarkdownAndDoesNotThrow() {
        assertThat(converter.convert(new MarkdownConversion(null, "{#asciidoc}\nText.\n{/asciidoc}", tmp, null, null,
                new JsonObject(), null))).isEmpty();
        assertThat(converter.convert(new MarkdownConversion(tmp.resolve("absent.adoc"), null, tmp, null, null,
                new JsonObject(), null))).isEmpty();
    }

    @Test
    void frontMatterAttributesAreWrittenAsText() {
        final JsonObject data = new JsonObject().put("asciidoc-attributes",
                new JsonObject().put("icons", "image").put("release", 2.2).put("sectanchors", true));
        assertThat(converter.frontMatterAttributes(data))
                .containsExactlyInAnyOrderEntriesOf(Map.of("icons", "image", "release", "2.2", "sectanchors", "true"));
        // A list is written as the page writes it, from the raw map, not as JSON.
        assertThat(converter.frontMatterAttributes(new JsonObject().put("asciidoc-attributes",
                new JsonObject().put("list", List.of("a", "b"))))).containsExactlyEntriesOf(Map.of("list", "[a, b]"));
        assertThat(converter.frontMatterAttributes(new JsonObject())).isEmpty();
        assertThat(converter.frontMatterAttributes(null)).isEmpty();
        assertThat(converter.frontMatterAttributes(new JsonObject().put("asciidoc-attributes", "not a map"))).isEmpty();
    }

    @Test
    void siteAttributesTrueBecomesAnEmptyValueAndUnsetMarkersAreKept() {
        assertThat(AsciidocMarkdownConverter.siteAttributes(
                Map.of("sectanchors", "true", "idprefix", "<<empty>>", "icons", "font", "!toc", "")))
                .containsExactlyInAnyOrderEntriesOf(Map.of("sectanchors", "", "idprefix", "", "icons", "font", "!toc", ""));
        assertThat(AsciidocMarkdownConverter.siteAttributes(null)).isEmpty();
    }

    @Test
    void theEmptyMarkerOfASiteAttributeGivesAnEmptyValue() throws IOException {
        final Path page = tmp.resolve("page.adoc");
        Files.writeString(page, "= Doc\n\nSee page{outfilesuffix} and [{idprefix}].\n\n"
                + "xref:other.adoc[Other] and link:other{outfilesuffix}[Other3].\n");
        final Map<String, String> configured = Map.of("outfilesuffix", "<<empty>>", "idprefix", "<<empty>>");
        assertThat(new AsciidocMarkdownConverter(AsciidocMarkdownConverter.siteAttributes(configured), Includes.SITE)
                .convert(page, tmp, Map.of(), Map.of(), null))
                .contains("# Doc\n\nSee page and \\[\\].\n\n[Other](../other/index.md) and [Other3](other).\n");
    }

    @Test
    void includesFollowTheSafeMode() {
        assertThat(AsciidocMarkdownConverter.includes("UNSAFE")).isEqualTo(Includes.ANY);
        assertThat(AsciidocMarkdownConverter.includes("unsafe")).isEqualTo(Includes.ANY);
        assertThat(AsciidocMarkdownConverter.includes("SECURE")).isEqualTo(Includes.NONE);
        assertThat(AsciidocMarkdownConverter.includes("SAFE")).isEqualTo(Includes.SITE);
        assertThat(AsciidocMarkdownConverter.includes("SERVER")).isEqualTo(Includes.SITE);
        assertThat(AsciidocMarkdownConverter.includes(null)).isEqualTo(Includes.SITE);
    }

    @Test
    void theTypedConfigurationReadsTheSameQuarkusAsciidocProperties() {
        final SmallRyeConfig config = new SmallRyeConfigBuilder()
                .withMapping(AsciidocCommonConfig.class)
                .withSources(new PropertiesConfigSource(Map.of(
                        "quarkus.asciidoc.attributes.sectanchors", "true",
                        "quarkus.asciidoc.attributes.icons", "font",
                        "quarkus.asciidoc.attributes.idprefix", "<<empty>>",
                        "quarkus.asciidoc.attributes.\"!toc\"", "true",
                        "quarkus.asciidoc.safe-mode", "unsafe"), "test", 100))
                .build();
        final AsciidocCommonConfig mapping = config.getConfigMapping(AsciidocCommonConfig.class);
        assertThat(mapping.attributes())
                .containsExactlyInAnyOrderEntriesOf(
                        Map.of("sectanchors", "true", "icons", "font", "idprefix", "<<empty>>", "!toc", "true"));
        // What the converter gets from it: the flag set, the marked value empty, the unset marker kept for the
        // conversion to apply.
        assertThat(AsciidocMarkdownConverter.siteAttributes(mapping.attributes()))
                .containsExactlyInAnyOrderEntriesOf(Map.of("sectanchors", "", "icons", "font", "idprefix", "", "!toc", ""));
        assertThat(mapping.safeMode()).isEqualTo("unsafe");
        assertThat(mapping.qute()).isFalse();
        // The defaults when nothing is set.
        final AsciidocCommonConfig defaults = new SmallRyeConfigBuilder().withMapping(AsciidocCommonConfig.class).build()
                .getConfigMapping(AsciidocCommonConfig.class);
        assertThat(defaults.attributes()).isEmpty();
        assertThat(defaults.safeMode()).isEqualTo("SAFE");
    }
}
