package io.quarkiverse.roq.frontmatter.runtime;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.vertx.core.json.JsonArray;

/**
 * Pure unit tests (no Quarkus runtime).
 * <p>
 * Features tested: RoqTemplateExtension static utility methods — word counting,
 * HTML stripping, word limiting, slugification, MIME type detection,
 * and JsonArray-to-strings conversion.
 */
@DisplayName("Roq FrontMatter - Template extension utility methods")
public class RoqTemplateExtensionUnitTest {

    @Test
    @DisplayName("numberOfWords counts words correctly")
    public void testNumberOfWords() {
        assertEquals(3L, RoqTemplateExtension.numberOfWords("hello world foo"));
    }

    @Test
    @DisplayName("numberOfWords returns 0 for empty string")
    public void testNumberOfWordsEmpty() {
        assertEquals(0L, RoqTemplateExtension.numberOfWords(""));
    }

    @Test
    @DisplayName("stripHtml removes all HTML tags")
    public void testStripHtml() {
        assertEquals("Hello World", RoqTemplateExtension.stripHtml("<div>Hello <b>World</b></div>"));
    }

    @Test
    @DisplayName("stripHtml returns null for null input")
    public void testStripHtmlNull() {
        assertNull(RoqTemplateExtension.stripHtml(null));
    }

    @Test
    @DisplayName("wordLimit truncates with ellipsis")
    public void testWordLimitTruncates() {
        assertEquals("one two...", RoqTemplateExtension.wordLimit("one two three four", 2));
    }

    @Test
    @DisplayName("wordLimit does not truncate short text")
    public void testWordLimitNoTruncation() {
        assertEquals("one two", RoqTemplateExtension.wordLimit("one two", 5));
    }

    @Test
    @DisplayName("slugify converts to URL-safe format")
    public void testSlugify() {
        assertEquals("Hello-World", RoqTemplateExtension.slugify("Hello World!"));
    }

    @Test
    @DisplayName("slugify with lowerCase=true lowercases the result")
    public void testSlugifyLowerCase() {
        assertEquals("hello-world", RoqTemplateExtension.slugify("Hello World!", true));
    }

    @Test
    @DisplayName("slugify with lowerCase=false preserves case")
    public void testSlugifyPreserveCase() {
        assertEquals("Hello-World", RoqTemplateExtension.slugify("Hello World!", false));
    }

    @Test
    @DisplayName("slugify with preservePath=true preserves slashes")
    public void testSlugifyPreservePath() {
        assertEquals("Hello/World", RoqTemplateExtension.slugify("Hello/World", false, true));
    }

    @Test
    @DisplayName("slugify with preservePath=false replaces slashes with hyphens")
    public void testSlugifyReplacePath() {
        assertEquals("Hello-World", RoqTemplateExtension.slugify("Hello/World", false, false));
    }

    @Test
    @DisplayName("slugify with lowerCase and preservePath combines both options")
    public void testSlugifyLowerAndPreservePath() {
        assertEquals("hello/world", RoqTemplateExtension.slugify("Hello/World", true, true));
    }

    @Test
    @DisplayName("mimeType resolves PDF")
    public void testMimeTypePdf() {
        assertEquals("application/pdf", RoqTemplateExtension.mimeType("doc.pdf"));
    }

    @Test
    @DisplayName("mimeType resolves PNG")
    public void testMimeTypePng() {
        assertEquals("image/png", RoqTemplateExtension.mimeType("img.png"));
    }

    @Test
    @DisplayName("asStrings handles JsonArray")
    public void testAsStringsJsonArray() {
        JsonArray array = new JsonArray(List.of("a", "b"));
        assertEquals(List.of("a", "b"), RoqTemplateExtension.asStrings(array));
    }

    @Test
    @DisplayName("asStrings handles comma-separated string")
    public void testAsStringsCommaSeparated() {
        List<String> result = RoqTemplateExtension.asStrings("java, quarkus, roq");
        assertEquals(List.of("java", "quarkus", "roq"), result);
    }

    @Test
    @DisplayName("asStrings returns empty list for unsupported type")
    public void testAsStringsUnsupportedType() {
        assertEquals(List.of(), RoqTemplateExtension.asStrings(42));
    }

    private static final String POST_URL = "https://example.org/blog/my-post/";

    @Test
    @DisplayName("absoluteUrls resolves a relative image against the page URL")
    public void testAbsoluteUrlsRelativeImage() {
        assertEquals("<img src=\"https://example.org/blog/my-post/diagram.png\" alt=\"x\">",
                RoqTemplateExtension.absoluteUrls("<img src=\"diagram.png\" alt=\"x\">", POST_URL));
    }

    @Test
    @DisplayName("absoluteUrls resolves root-relative and parent-relative URLs")
    public void testAbsoluteUrlsRootAndParentRelative() {
        assertEquals("<a href=\"https://example.org/docs/intro\">a</a><img src=\"https://example.org/blog/shared.png\">",
                RoqTemplateExtension.absoluteUrls("<a href=\"/docs/intro\">a</a><img src=\"../shared.png\">", POST_URL));
    }

    @Test
    @DisplayName("absoluteUrls keeps the site base path of the page URL")
    public void testAbsoluteUrlsWithBasePath() {
        assertEquals("<img src=\"https://example.org/site/posts/p/a.png\">",
                RoqTemplateExtension.absoluteUrls("<img src=\"a.png\">", "https://example.org/site/posts/p/"));
    }

    @Test
    @DisplayName("absoluteUrls leaves absolute, protocol-relative, fragment and other-scheme URLs alone")
    public void testAbsoluteUrlsLeavesOthersAlone() {
        String html = "<a href=\"https://other.org/x\">a</a><a href=\"#section\">b</a>"
                + "<a href=\"mailto:a@b.c\">c</a><img src='//cdn.example.org/y.png'><img src=\"data:image/png;base64,AA==\">"
                + "<a href=\"\">empty</a>";
        assertEquals(html, RoqTemplateExtension.absoluteUrls(html, POST_URL));
    }

    @Test
    @DisplayName("absoluteUrls keeps quote style and ignores other attributes and text")
    public void testAbsoluteUrlsQuotesAndOtherAttributes() {
        assertEquals("<img class=\"a\" src='https://example.org/blog/my-post/sub/b.png' data-src=\"c.png\"> src=\"d.png\"",
                RoqTemplateExtension.absoluteUrls("<img class=\"a\" src='sub/b.png' data-src=\"c.png\"> src=\"d.png\"",
                        POST_URL));
    }

    @Test
    @DisplayName("absoluteUrls leaves escaped markup in code samples alone")
    public void testAbsoluteUrlsCodeSample() {
        String html = "<pre><code>&lt;img src=\"logo.png\"&gt; and <a href=\"x\">link</a></code></pre>";
        assertEquals(
                "<pre><code>&lt;img src=\"logo.png\"&gt; and <a href=\"https://example.org/blog/my-post/x\">link</a></code></pre>",
                RoqTemplateExtension.absoluteUrls(html, POST_URL));
    }

    @Test
    @DisplayName("absoluteUrls resolves video poster and source")
    public void testAbsoluteUrlsVideo() {
        assertEquals(
                "<video poster=\"https://example.org/blog/my-post/p.jpg\"><source src=\"https://example.org/blog/my-post/v.mp4\"></video>",
                RoqTemplateExtension.absoluteUrls("<video poster=\"p.jpg\"><source src=\"v.mp4\"></video>", POST_URL));
    }

    @Test
    @DisplayName("absoluteUrls resolves to site paths when the base URL is a path")
    public void testAbsoluteUrlsWithPathBase() {
        assertEquals("<img src=\"/blog/my-post/a.png\"><a href=\"/docs\">d</a>",
                RoqTemplateExtension.absoluteUrls("<img src=\"a.png\"><a href=\"/docs\">d</a>", "/blog/my-post/"));
    }

    @Test
    @DisplayName("absoluteUrls returns the HTML unchanged without a usable base URL")
    public void testAbsoluteUrlsWithoutBase() {
        String html = "<img src=\"a.png\">";
        assertEquals(html, RoqTemplateExtension.absoluteUrls(html, null));
        assertEquals(html, RoqTemplateExtension.absoluteUrls(html, ""));
        assertEquals(html, RoqTemplateExtension.absoluteUrls(html, "relative/base/"));
        assertNull(RoqTemplateExtension.absoluteUrls(null, POST_URL));
    }
}
