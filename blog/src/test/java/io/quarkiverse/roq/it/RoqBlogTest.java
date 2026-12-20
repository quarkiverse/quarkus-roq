
package io.quarkiverse.roq.it;

import java.nio.file.Files;
import java.nio.file.Path;

import io.quarkiverse.roq.testing.RoqAndRoll;
import io.quarkiverse.roq.testing.RoqLinks;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;
import io.restassured.response.ValidatableResponse;
import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
@RoqAndRoll
public class RoqBlogTest {

    @Test
    public void testIndex() {
        RestAssured.when().get("/").then().statusCode(200).log().everything()
                .body(containsString("Static</span> Sites")).body(containsString("Imagined for AI"))
                .body(containsString("&copy; ROQ")).body(containsString("data-github-source"));
    }

    @Test
    public void testTag() {
        RestAssured.when().get("/posts/tag/cool-stuff").then().statusCode(200).body(containsString("cool-stuff"));
    }

    @Test
    public void testSpecialNameFile() {
        RestAssured.when().get("/posts/roq-n-roll-your-tests/c'est de la poussière d'étoile.webp").then()
                .statusCode(200);
        RestAssured.when().get("/posts/do-you-want-to-publish-a-blog-post-series/series.foo.webp").then()
                .statusCode(200);
    }

    @Test
    public void testPosts() {
        RestAssured.when().get("/posts/welcome-to-roq").then().statusCode(200)
                .body(containsString("<p>Hello folks,</p>"))
                .body(containsString("<h1 class=\"page-title\">Welcome to Roq!</h1>"))
                .body(containsString("&copy; ROQ"));
    }

    @Test
    public void testPostsAsciidoc() {
        ValidatableResponse body = RestAssured.when().get("/posts/write-your-blog-posts-in-asciidoc").then()
                .statusCode(200).body(containsString("Writing content is AsciiDoc format is an absolut no brainer"))
                .body(containsString(
                        "<code class=\"language-shell hljs\" data-lang=\"shell\">roq add plugin:asciidoc</code>"))
                .body(containsString("&copy; ROQ"));
        System.out.println(body.extract().body().asString());
    }

    @Test
    public void testPage() {
        RestAssured.when().get("/events").then().statusCode(200)
                .body(containsString("<h2 class=\"event-title\">Roq 2.0</h2>")).body(containsString("&copy; ROQ"));
    }

    @Test
    public void testAlias() {
        RestAssured.when().get("/first-roq-article-ever/").then().statusCode(200)
                .body(containsString("url=/posts/welcome-to-roq/"));
    }

    @Test
    public void testRss() {
        RestAssured.when().get("/rss.xml").then().statusCode(200).body(startsWith("<rss xmlns:dc="))
                .body(endsWith("</rss>\n"));
    }

    @Test
    public void testLlmsTxt() {
        RestAssured.when().get("/llms.txt").then().statusCode(200).contentType(containsString("text/plain"))
                .body(startsWith("## Using Roq")).body(containsString("## Posts")).body(containsString("## Pages"))
                .body(containsString("[Welcome to Roq!]")).body(not(containsString("<")));
    }

    @Test
    public void testLlmsFullTxt() {
        RestAssured.when().get("/llms-full.txt").then().statusCode(200).contentType(containsString("text/plain"))
                .body(startsWith("## Using Roq")).body(containsString("## Posts"))
                .body(containsString("### [Welcome to Roq!]")).body(not(containsString("<div")))
                .body(not(containsString("<p>")));
    }

    @Test
    public void testSitemap() {
        RestAssured.when().get("/sitemap.xml").then().statusCode(200).body(containsString("<urlset"))
                .body(containsString("<loc>/</loc>")).body(containsString("<loc>/posts/tag/plugin/</loc>"))
                .body(not(containsString("<loc>/404.html</loc>"))).body(containsString("</urlset>"));
    }

    @Test
    public void testMarkdownTwinFromMarkdownSource() {
        // A Markdown page publishes its verbatim source at <page-url>index.md (not the rendered HTML page, which carries
        // the "&copy; ROQ" site footer).
        RestAssured.when().get("/posts/welcome-to-roq/index.md").then().statusCode(200)
                .body(startsWith("# Welcome to Roq!\n\nHello folks,"))
                .body(not(containsString("&copy; ROQ")));
        // Qute's {| ... |} escape delimiters are removed, as on the page.
        RestAssured.when().get("/plugin/toc/index.md").then().statusCode(200)
                .body(containsString("Add `{page.tocHtml}` to a layout:"))
                .body(not(containsString("{|")));
        // A page with qute: false is escaped: its twin has the text without the escape wrapper.
        RestAssured.when().get("/posts/create-a-blog-with-roq/index.md").then().statusCode(200)
                .body(startsWith("# Create your own Blog with Roq (30min)\n\nSo you want a blog."))
                .body(not(containsString("|||")));
    }

    @Test
    public void testMarkdownTwinFromAsciidocSource() {
        // An AsciiDoc page (docs/basics.adoc uses include::) is converted in-process to Markdown at <page-url>index.md:
        // includes resolved (no include:: left), content from an included file is inlined, attributes substituted, source
        // blocks fenced, and it is Markdown, not HTML.
        RestAssured.when().get("/docs/basics/index.md").then().statusCode(200)
                .body(startsWith("# Roq the basics"))
                .body(containsString("## Directory Structure"))
                .body(containsString("```yaml"))
                .body(containsString("blog/content/docs/basics.adoc"))
                .body(not(containsString("include::")))
                .body(not(containsString(":imagesdir:")))
                .body(not(containsString("{doc-name}")))
                .body(not(containsString("&copy; ROQ")));
        // The twin sits inside the page's directory, never beside it: a sibling basics.md lets hosts that resolve an
        // extensionless request to a file (surge.sh does) answer /docs/basics with the twin instead of the page.
        RestAssured.when().get("/docs/basics.md").then().statusCode(404);
    }

    @Test
    public void testTwinTitleIgnoresACommentInACodeBlock() {
        // The aliases plugin page has no heading of its own, only a `# content/...` comment inside a yaml code block.
        RestAssured.when().get("/plugin/aliases/index.md").then().statusCode(200)
                .body(startsWith("# Aliases\n\nCreate one or many aliases"));
    }

    @Test
    public void testTwinUsesThePageAsciidocAttributes() {
        // markups/twin-attributes.adoc sets asciidoc-attributes in its front matter; the twin resolves them as the page.
        RestAssured.when().get("/markups/twin-attributes/").then().statusCode(200)
                .body(containsString("Release 2.2 of Roq."));
        RestAssured.when().get("/markups/twin-attributes/index.md").then().statusCode(200)
                .body(containsString("Release 2.2 of Roq."));
    }

    @Test
    public void testTwinWrittenToDisk() {
        Path twin = RoqLinks.outputDir().resolve("posts/welcome-to-roq/index.md");
        assertTrue(Files.exists(twin), "Markdown twin should be written to the generated site: " + twin);
    }

    @Test
    public void testTwinEndsWithALinkToLlmsTxt() {
        // The site publishes /llms.txt, so each twin ends with a link to it: a twin has no navigation of its own.
        RestAssured.when().get("/posts/welcome-to-roq/index.md").then().statusCode(200)
                .body(containsString("\n\n---\n\nFor the list of all pages on this site, see [llms.txt]("))
                .body(endsWith("/llms.txt).\n"));
        RestAssured.when().get("/docs/basics/index.md").then().statusCode(200)
                .body(endsWith("/llms.txt).\n"));
    }

    @Test
    public void testTwinOptOut() {
        // markups/twin-optout.md sets `mdtwin: false`, so no twin is published; the key is independent of `llmstxt`, so
        // the page is still listed in llms.txt.
        RestAssured.when().get("/markups/twin-optout/index.md").then().statusCode(404);
        RestAssured.when().get("/llms.txt").then().statusCode(200)
                .body(containsString("[Twin Opt-Out Test](/markups/twin-optout/)"));
    }

    @Test
    public void testTwinNoIndexAll() {
        // markups/twin-no-index-all.md sets `no-index-all: true`, so no twin is published.
        RestAssured.when().get("/markups/twin-no-index-all/index.md").then().statusCode(404);
        // markups/twin-no-index-all-kept.md also sets `mdtwin: true`, which wins over `no-index-all`.
        RestAssured.when().get("/markups/twin-no-index-all-kept/index.md").then().statusCode(200)
                .body(startsWith("# Twin no-index-all kept\n\nThis page sets `no-index-all: true` and `mdtwin: true`"));
    }

    @Test
    public void testAlternateLinkAdvertisesTheTwin() {
        // A page with a twin carries a link rel="alternate" to it in its head, with the same base as its canonical link.
        final String page = RestAssured.when().get("/docs/basics/").then().statusCode(200).extract().asString();
        final String canonical = attributeValue(page, "<link rel=\"canonical\" href=\"");
        assertNotNull(canonical, "the page has a canonical link");
        assertTrue(canonical.endsWith("/docs/basics/"), canonical);
        assertEquals(canonical + "index.md", attributeValue(page, "<link rel=\"alternate\" type=\"text/markdown\" href=\""));
    }

    private static String attributeValue(String html, String prefix) {
        final int start = html.indexOf(prefix);
        if (start < 0) {
            return null;
        }
        final int end = html.indexOf('"', start + prefix.length());
        return end < 0 ? null : html.substring(start + prefix.length(), end);
    }

    @Test
    public void testNoAlternateLinkWithoutATwin() {
        // The link is driven by the twins that were generated, never by the page type: neither the opted-out page nor
        // the empty page, whose twin would be empty and is not published, advertises one, and neither has a twin.
        RestAssured.when().get("/markups/twin-empty/index.md").then().statusCode(404);
        RestAssured.when().get("/markups/twin-empty/").then().statusCode(200)
                .body(not(containsString("text/markdown")));
        RestAssured.when().get("/markups/twin-optout/").then().statusCode(200)
                .body(not(containsString("text/markdown")));
    }

    @Test
    public void testSeoAlternatesFalseHidesTheLink() {
        // markups/twin-no-alternate.md sets `seoAlternates: false`, which wins over the plugin's data: no link, but a twin.
        RestAssured.when().get("/markups/twin-no-alternate/index.md").then().statusCode(200);
        RestAssured.when().get("/markups/twin-no-alternate/").then().statusCode(200)
                .body(not(containsString("text/markdown")));
    }

    @Test
    public void testOwnSeoAlternatesKeepTheTwinLink() {
        // markups/twin-own-alternates.md sets its own seoAlternates list: the plugin adds the twin's entry after it.
        final String page = RestAssured.when().get("/markups/twin-own-alternates/").then().statusCode(200).extract()
                .asString();
        final int own = page.indexOf("<link rel=\"alternate\" type=\"application/rss+xml\" href=\"/rss.xml\" />");
        final int twin = page.indexOf("<link rel=\"alternate\" type=\"text/markdown\" href=\"");
        assertTrue(own >= 0, "the page's own entry is rendered");
        assertTrue(twin > own, "the twin's entry comes after the page's own entry");
        assertTrue(attributeValue(page, "<link rel=\"alternate\" type=\"text/markdown\" href=\"")
                .endsWith("/markups/twin-own-alternates/index.md"));
    }

    @Test
    public void testLinks() {
        assertFalse(RoqLinks.collect().isEmpty(), "Should collect links from the generated site");
        assertTrue(RoqLinks.checkInternal().isEmpty(), "Should have no broken internal links");
    }
}
