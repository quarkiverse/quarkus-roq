package io.quarkiverse.roq.frontmatter.runtime.utils;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Roq FrontMatter - HtmlUrls")
public class HtmlUrlsTest {

    private static final String POST_URL = "https://example.org/blog/my-post/";

    @Test
    @DisplayName("absoluteUrls resolves a relative image against the page URL")
    public void testAbsoluteUrlsRelativeImage() {
        assertEquals("<img src=\"https://example.org/blog/my-post/diagram.png\" alt=\"x\">",
                HtmlUrls.absolutize("<img src=\"diagram.png\" alt=\"x\">", POST_URL));
    }

    @Test
    @DisplayName("absoluteUrls resolves root-relative and parent-relative URLs")
    public void testAbsoluteUrlsRootAndParentRelative() {
        assertEquals("<a href=\"https://example.org/docs/intro\">a</a><img src=\"https://example.org/blog/shared.png\">",
                HtmlUrls.absolutize("<a href=\"/docs/intro\">a</a><img src=\"../shared.png\">", POST_URL));
    }

    @Test
    @DisplayName("absoluteUrls keeps the site base path of the page URL")
    public void testAbsoluteUrlsWithBasePath() {
        assertEquals("<img src=\"https://example.org/site/posts/p/a.png\">",
                HtmlUrls.absolutize("<img src=\"a.png\">", "https://example.org/site/posts/p/"));
    }

    @Test
    @DisplayName("absoluteUrls leaves absolute, protocol-relative, fragment and other-scheme URLs alone")
    public void testAbsoluteUrlsLeavesOthersAlone() {
        String html = "<a href=\"https://other.org/x\">a</a><a href=\"#section\">b</a>"
                + "<a href=\"mailto:a@b.c\">c</a><img src='//cdn.example.org/y.png'><img src=\"data:image/png;base64,AA==\">"
                + "<a href=\"\">empty</a>";
        assertEquals(html, HtmlUrls.absolutize(html, POST_URL));
    }

    @Test
    @DisplayName("absoluteUrls keeps quote style and ignores other attributes and text")
    public void testAbsoluteUrlsQuotesAndOtherAttributes() {
        assertEquals("<img class=\"a\" src='https://example.org/blog/my-post/sub/b.png' data-src=\"c.png\"> src=\"d.png\"",
                HtmlUrls.absolutize("<img class=\"a\" src='sub/b.png' data-src=\"c.png\"> src=\"d.png\"",
                        POST_URL));
    }

    @Test
    @DisplayName("absoluteUrls leaves escaped markup in code samples alone")
    public void testAbsoluteUrlsCodeSample() {
        String html = "<pre><code>&lt;img src=\"logo.png\"&gt; and <a href=\"x\">link</a></code></pre>";
        assertEquals(
                "<pre><code>&lt;img src=\"logo.png\"&gt; and <a href=\"https://example.org/blog/my-post/x\">link</a></code></pre>",
                HtmlUrls.absolutize(html, POST_URL));
    }

    @Test
    @DisplayName("absoluteUrls resolves video poster and source")
    public void testAbsoluteUrlsVideo() {
        assertEquals(
                "<video poster=\"https://example.org/blog/my-post/p.jpg\"><source src=\"https://example.org/blog/my-post/v.mp4\"></video>",
                HtmlUrls.absolutize("<video poster=\"p.jpg\"><source src=\"v.mp4\"></video>", POST_URL));
    }

    @Test
    @DisplayName("absoluteUrls resolves to site paths when the base URL is a path")
    public void testAbsoluteUrlsWithPathBase() {
        assertEquals("<img src=\"/blog/my-post/a.png\"><a href=\"/docs\">d</a>",
                HtmlUrls.absolutize("<img src=\"a.png\"><a href=\"/docs\">d</a>", "/blog/my-post/"));
    }

    @Test
    @DisplayName("absoluteUrls returns the HTML unchanged without a usable base URL")
    public void testAbsoluteUrlsWithoutBase() {
        String html = "<img src=\"a.png\">";
        assertEquals(html, HtmlUrls.absolutize(html, null));
        assertEquals(html, HtmlUrls.absolutize(html, ""));
        assertEquals(html, HtmlUrls.absolutize(html, "relative/base/"));
        assertNull(HtmlUrls.absolutize(null, POST_URL));
    }

    @Test
    @DisplayName("absolutize handles srcset, unquoted values and '>' inside attribute values")
    public void testRobustness() {
        assertEquals("<img srcset=\"https://example.org/blog/my-post/a.png 1x, https://example.org/blog/my-post/b.png 2x\">",
                HtmlUrls.absolutize("<img srcset=\"a.png 1x, b.png 2x\">", POST_URL));
        assertEquals("<img src=https://example.org/blog/my-post/a.png>", HtmlUrls.absolutize("<img src=a.png>", POST_URL));
        assertEquals("<img alt=\"a > b\" src=\"https://example.org/blog/my-post/a.png\">",
                HtmlUrls.absolutize("<img alt=\"a > b\" src=\"a.png\">", POST_URL));
        assertEquals("<IMG SRC=\"https://example.org/blog/my-post/a.png\">",
                HtmlUrls.absolutize("<IMG SRC=\"a.png\">", POST_URL));
    }

    @Test
    @DisplayName("absolutize handles spaces, query-only URLs, bases without path and malformed HTML")
    public void testEdgeCases() {
        assertEquals("<img src=\"https://example.org/blog/my-post/my%20img.png\">",
                HtmlUrls.absolutize("<img src=\"my img.png\">", POST_URL));
        assertEquals("<a href=\"https://example.org/blog/my-post/?page=2\">n</a>",
                HtmlUrls.absolutize("<a href=\"?page=2\">n</a>", POST_URL));
        assertEquals("<img src=\"https://example.org/a.png\">",
                HtmlUrls.absolutize("<img src=\"a.png\">", "https://example.org"));
        String broken = "<img src=\"a.png <a href='x <p>text</p> < 3 <b";
        assertDoesNotThrow(() -> HtmlUrls.absolutize(broken, POST_URL));
    }
}
