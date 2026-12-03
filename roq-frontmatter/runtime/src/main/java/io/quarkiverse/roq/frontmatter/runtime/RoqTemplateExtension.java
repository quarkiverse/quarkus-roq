package io.quarkiverse.roq.frontmatter.runtime;

import java.net.URI;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.quarkiverse.roq.frontmatter.runtime.model.*;
import io.quarkiverse.roq.frontmatter.runtime.utils.TemplateLink;
import io.quarkiverse.tools.stringpaths.StringPaths;
import io.quarkus.qute.TemplateExtension;
import io.quarkus.qute.TemplateExtension.TemplateAttribute;
import io.quarkus.qute.TemplateInstance;
import io.vertx.core.http.impl.MimeMapping;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

@TemplateExtension
public class RoqTemplateExtension {

    private static final int QUTE_FALLBACK_PRIORITY = -2;

    private static final Pattern COUNT_WORDS = Pattern.compile("\\b\\w+\\b");
    private static final Pattern STRIP_HTML_PATTERN = Pattern.compile("<[^>]*>");
    private static final Pattern BR_PATTERN = Pattern.compile("(?i)<br\\s*/?>");
    private static final Pattern BLOCK_CLOSE_PATTERN = Pattern
            .compile("(?i)</(p|h[1-6]|div|blockquote|ul|ol|table)\\s*>");
    private static final Pattern LI_CLOSE_PATTERN = Pattern.compile("(?i)</li\\s*>");
    private static final Pattern SPACES_PATTERN = Pattern.compile("[ \\t]+");
    private static final Pattern TRAILING_SPACES_PATTERN = Pattern.compile(" *\\n");
    private static final Pattern MULTI_NEWLINES_PATTERN = Pattern.compile("\\n{3,}");
    // An HTML start tag; escaped markup in code samples (&lt;img src="...") is not matched
    private static final Pattern START_TAG_PATTERN = Pattern.compile("<[a-zA-Z][^<>]*>");
    private static final Pattern URL_ATTRIBUTE_PATTERN = Pattern.compile("(\\s(?:src|href|poster)\\s*=\\s*)([\"'])(.*?)\\2",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern URI_SCHEME_PATTERN = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:.*");

    /**
     * Returns the number of words in the given text.<br>
     * Example: "{'hello world'.numberOfWords}" → 2.
     */
    public static long numberOfWords(String text) {
        return COUNT_WORDS.matcher(text).results().count();
    }

    /**
     * Returns the collection for the given key.<br>
     * Example: "{site.collections.posts}".
     */
    @TemplateExtension(matchName = "*", priority = QUTE_FALLBACK_PRIORITY)
    public static RoqCollection collection(RoqCollections collections, String key) {
        return collections.get(key);
    }

    /**
     * Returns the estimated reading time (in minutes) for the given page based on the page content.<br>
     * Example: "{page.readTime}" → 4.
     */
    public static Long readTime(Page page) {
        final String text = stripHtml(page.site().pageContent(page));
        final long count = numberOfWords(text);
        return ceilDiv(count, 200);
    }

    /**
     * Returns the content abstract for the given page (75 first words), adds "..." if truncated.<br>
     * Example: "{page.contentAbstract}".
     */
    public static String contentAbstract(Page page) {
        return contentAbstract(page, 75);
    }

    /**
     * Returns the content abstract for the given page limited to the given limit in words, adds "..." if truncated.<br>
     * Example: "{page.contentAbstract(10)}".
     */
    public static String contentAbstract(Page page, int limit) {
        return contentAbstract(page.content(), limit);
    }

    /**
     * Returns the content abstract for the given html content limited to the given limit in words, adds "..." if truncated.<br>
     * Example: "{'<div>Hello World</div>'.contentAbstract(10)}".
     */
    public static String contentAbstract(String htmlContent, int limit) {
        return wordLimit(stripHtml(htmlContent), limit);
    }

    // ── Page link placeholder extensions ──────────────────────────────────

    /**
     * Returns the lowercased slug for this page (matches the {@code :slug} link placeholder).<br>
     * Resolved from FM {@code slug} key, then {@code title}, then the source file name.<br>
     * Example: "{page.slug}" → "my-post-title".
     */
    public static String slug(Page page) {
        return TemplateLink.resolveSlug(page.source(), page.data()).toLowerCase();
    }

    /**
     * Returns the case-preserving slug for this page (matches the {@code :Slug} link placeholder).<br>
     * Resolved from FM {@code slug} key, then {@code title}, then the source file name.<br>
     * Example: "{page.Slug}" → "My-Post-Title".
     */
    @TemplateExtension(matchName = "Slug")
    public static String slugCasePreserving(Page page) {
        return TemplateLink.resolveSlug(page.source(), page.data());
    }

    /**
     * Returns the lowercased name for this page (matches the {@code :name} link placeholder).<br>
     * This is the slugified source file name (with date prefix removed).<br>
     * Example: "{page.name}" → "my-post".
     */
    @TemplateExtension(matchName = "name")
    public static String pageName(Page page) {
        return TemplateLink.resolveName(page.source()).toLowerCase();
    }

    /**
     * Returns the case-preserving name for this page (matches the {@code :Name} link placeholder).<br>
     * This is the slugified source file name (with date prefix removed).<br>
     * Example: "{page.Name}" → "My-Post".
     */
    @TemplateExtension(matchName = "Name")
    public static String pageNameCasePreserving(Page page) {
        return TemplateLink.resolveName(page.source());
    }

    /**
     * Returns the text part of this string by stripping all html tags.<br>
     * Example: "{'<div>Hello World</div>'.stripHtml}" → "Hello World".
     */
    public static String stripHtml(String html) {
        if (html == null) {
            return null;
        }
        return STRIP_HTML_PATTERN.matcher(html).replaceAll("");
    }

    /**
     * Returns the text part of this string by stripping all html tags.<br>
     * When {@code preserveParagraphs} is true, block-level HTML elements are converted to line breaks
     * and HTML entities are decoded, producing readable plain text with paragraph structure.<br>
     * Example: "{'
     * <p>
     * Hello
     * </p>
     * <p>
     * World
     * </p>
     * '.stripHtml(true)}" → "Hello\n\nWorld".
     */
    public static String stripHtml(String html, boolean preserveParagraphs) {
        if (!preserveParagraphs) {
            return stripHtml(html);
        }
        if (html == null || html.isEmpty()) {
            return "";
        }
        String text = html;
        text = BR_PATTERN.matcher(text).replaceAll("\n");
        text = BLOCK_CLOSE_PATTERN.matcher(text).replaceAll("\n\n");
        text = LI_CLOSE_PATTERN.matcher(text).replaceAll("\n");
        text = STRIP_HTML_PATTERN.matcher(text).replaceAll("");
        text = text.replace("&amp;", "&").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&nbsp;", " ");
        text = SPACES_PATTERN.matcher(text).replaceAll(" ");
        text = TRAILING_SPACES_PATTERN.matcher(text).replaceAll("\n");
        text = MULTI_NEWLINES_PATTERN.matcher(text).replaceAll("\n\n");
        return text.strip();
    }

    /**
     * Returns the given HTML with the relative URLs of its {@code src}, {@code href} and {@code poster} attributes
     * made absolute, resolved against the given base URL the same way a browser would resolve them on that page.<br>
     * Use it when a page's content is shown somewhere other than the page itself, such as an RSS feed: a file
     * attached to a directory page is usually referenced relatively (e.g. {@code <img src="diagram.png">}), which
     * a feed reader would otherwise resolve against the feed URL.<br>
     * URLs that are already absolute, protocol-relative ({@code //...}), fragments ({@code #...}) or use another
     * scheme ({@code mailto:}, {@code data:}...) are left as they are.<br>
     * When the base URL is only a path (no {@code site.url} configured), the URLs are resolved to paths from the
     * site root instead.<br>
     * Example: "{post.content.absoluteUrls(post.url.absolute)}".
     *
     * @param html the rendered HTML
     * @param baseUrl the absolute URL of the page the HTML belongs to
     */
    public static String absoluteUrls(String html, String baseUrl) {
        if (html == null || html.isEmpty() || baseUrl == null || baseUrl.isEmpty()) {
            return html;
        }
        final URI base;
        try {
            base = URI.create(baseUrl);
        } catch (IllegalArgumentException e) {
            return html;
        }
        if (!base.isAbsolute() && !baseUrl.startsWith("/")) {
            return html;
        }
        Matcher tags = START_TAG_PATTERN.matcher(html);
        StringBuilder sb = new StringBuilder(html.length());
        while (tags.find()) {
            tags.appendReplacement(sb, Matcher.quoteReplacement(absoluteUrlsInTag(tags.group(), base)));
        }
        tags.appendTail(sb);
        return sb.toString();
    }

    private static String absoluteUrlsInTag(String tag, URI base) {
        Matcher m = URL_ATTRIBUTE_PATTERN.matcher(tag);
        StringBuilder sb = new StringBuilder(tag.length());
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(
                    m.group(1) + m.group(2) + resolveUrl(base, m.group(3)) + m.group(2)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String resolveUrl(URI base, String url) {
        if (url.isEmpty() || url.startsWith("#") || url.startsWith("//") || URI_SCHEME_PATTERN.matcher(url).matches()) {
            return url;
        }
        try {
            return base.resolve(url).toString();
        } catch (IllegalArgumentException e) {
            return url;
        }
    }

    /**
     * Returns the same text with a limit on the number of words, adds "..." if truncated.<br>
     * Example: "{'Hello World'.wordLimit(1)}" → "Hello...".
     */
    public static String wordLimit(String text, int limit) {
        Matcher m = COUNT_WORDS.matcher(text);
        int count = 0;
        int end = -1;

        while (m.find()) {
            count++;
            if (count == limit) {
                end = m.end();
                break;
            }
        }

        if (end == -1 || end >= text.length()) {
            return text;
        } else {
            return text.substring(0, end).trim() + "...";
        }
    }

    /**
     * Returns the slugified version of the given text.
     * Example: "{'Hello World'.slugify}" → "Hello-World".
     */
    public static String slugify(String text) {
        return StringPaths.slugify(text, false, false);
    }

    /**
     * Returns the slugified version of the given text with optional case and path control,
     * matching the underlying {@code StringPaths.slugify} behaviour.
     * <ul>
     * <li>{@code slugify(false)} — case-preserving (default), slashes replaced with hyphens</li>
     * <li>{@code slugify(true)} — lowercased, slashes replaced with hyphens (matches URL generation)</li>
     * </ul>
     * Example: "{'Hello World'.slugify(true)}" → "hello-world".
     *
     * @param text the text to slugify
     * @param lowerCase when {@code true}, the result is lowercased
     * @return the slugified text
     */
    public static String slugify(String text, boolean lowerCase) {
        String result = StringPaths.slugify(text, false, false);
        return lowerCase ? result.toLowerCase() : result;
    }

    /**
     * Returns the slugified version of the given text with full control over case and path separators,
     * matching the underlying {@code StringPaths.slugify} behaviour.
     * <ul>
     * <li>{@code slugify(true, false)} — lowercased, slashes replaced with hyphens (matches URL generation)</li>
     * <li>{@code slugify(false, true)} — case-preserving, slashes preserved (for path-like segments)</li>
     * </ul>
     * Example: "{'Hello/World'.slugify(true, true)}" → "hello/world".
     *
     * @param text the text to slugify
     * @param lowerCase when {@code true}, the result is lowercased
     * @param preservePath when {@code true}, slashes ({@code /}) are preserved instead of replaced with hyphens
     * @return the slugified text
     */
    public static String slugify(String text, boolean lowerCase, boolean preservePath) {
        String result = StringPaths.slugify(text, preservePath, false);
        return lowerCase ? result.toLowerCase() : result;
    }

    /**
     * Normalizes a Front Matter (FM) data field into a list of strings,
     * regardless of whether it's originally defined as:
     * <ul>
     * <li>A list of strings</li>
     * <li>A single string containing values separated by commas (`,`), semicolons (`;`), or tabs</li>
     * </ul>
     *
     * @param o the input object representing the FM data field
     * @return a list of normalized string values
     */
    @SuppressWarnings("unchecked")
    public static List<String> asStrings(Object o) {
        if (o instanceof String i) {
            return Arrays.stream(i.split("[, \t;]"))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .toList();
        }
        if (o instanceof JsonArray i) {
            return i.getList();
        }
        return List.of();
    }

    /**
     * Returns the Mime Type for the given file name based on the extension.<br>
     * Example: "{'foo.pdf'.mimeType}" → "application/pdf".
     */
    public static String mimeType(String fileName) {
        return MimeMapping.getMimeTypeForFilename(fileName);
    }

    /**
     * Returns a list of JsonObject. All items must be Json objects.
     */
    @SuppressWarnings({ "unchecked", "rawtypes" })
    public static List<JsonObject> asJsonObjects(JsonArray jsonArray) {
        return jsonArray.stream().map(item -> {
            if (item instanceof JsonObject o) {
                return o;
            } else {
                throw new RuntimeException(
                        "asJsonObjects should only be called if all items are instance of JsonObject (not: %s)"
                                .formatted(item));
            }
        }).toList();
    }

    /**
     * Returns the first N documents from the list as featured items.
     * Example: "{posts.featured(2)}".
     */
    public static List<DocumentPage> featured(List<DocumentPage> list, int count) {
        return list.subList(0, Math.min(count, list.size()));
    }

    /**
     * Returns all documents after the first N.
     * Example: "{posts.rest(2)}".
     */
    public static List<DocumentPage> rest(List<DocumentPage> list, int count) {
        return count >= list.size() ? List.of() : list.subList(count, list.size());
    }

    /**
     * Returns a new list with the elements of the given list in random order.
     */
    public static <T> List<T> randomise(List<T> l) {
        final ArrayList<T> list = new ArrayList<>(l);
        Collections.shuffle(list);
        return list;
    }

    /**
     * Returns a new list with all the documents that matches the given value for the key (in the FM data).<br>
     * Example: "{list.filter('author', 'john')}" → Only the documents where the author is john.
     */
    public static List<DocumentPage> filter(List<DocumentPage> list, String key, Object value) {
        return list.stream().filter(p -> Objects.equals(p.data().getValue(key), value)).toList();
    }

    /**
     * Returns a new list containing only the documents dated in the future.<br>
     * This only works when future is enabled on the collection.
     */
    public static List<DocumentPage> future(List<DocumentPage> list) {
        return list.stream().filter(d -> d.date() != null && d.date().isAfter(ZonedDateTime.now())).toList();
    }

    /**
     * Returns a new list containing only the documents dated in the past.
     */
    public static List<DocumentPage> past(List<DocumentPage> list) {
        return list.stream().filter(d -> d.date() != null && d.date().isBefore(ZonedDateTime.now())).toList();
    }

    /**
     * Returns a new list with all documents sorted by the given front-matter field
     * (String comparison). Sorting can be reversed.<br>
     * Example: "{list.sortBy('author', true)}" → sorts by the "author" field in descending order.
     */
    public static List<DocumentPage> sortBy(List<DocumentPage> list, String key, boolean reverse) {
        Comparator<DocumentPage> comparing = Comparator.comparing(p -> p.data().getString(key));
        if (reverse) {
            comparing = comparing.reversed();
        }
        return list.stream().sorted(comparing).toList();
    }

    /**
     * Returns a new list with all documents sorted by their date.
     * Sorting can be reversed using the {@code reverse} flag.<br>
     * Example: {@code list.sortByDate(true)} → sorts by date in descending order.
     */
    public static List<DocumentPage> sortByDate(List<DocumentPage> list, boolean reverse) {
        Comparator<DocumentPage> comparing = Comparator.comparing(Page::date, Comparator.nullsLast(Comparator.naturalOrder()));
        if (reverse) {
            comparing = comparing.reversed();
        }
        return list.stream().sorted(comparing).toList();
    }

    // ── Date formatting ──────────────────────────────────────────────────

    private static final DateTimeFormatter RFC_822 = DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss Z",
            Locale.ENGLISH);

    /**
     * Returns the ISO 8601 date-time string (e.g. "2024-03-15T10:30:00+01:00").<br>
     * Example: "{page.date.iso}".
     */
    public static String iso(ZonedDateTime date) {
        return date.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    /**
     * Returns the ISO 8601 date string (e.g. "2024-03-15").<br>
     * Example: "{page.date.isoDate}".
     */
    public static String isoDate(ZonedDateTime date) {
        return date.format(DateTimeFormatter.ISO_LOCAL_DATE);
    }

    /**
     * Returns a formatted date string. Accepts either a {@link FormatStyle} name (short, medium, long, full)
     * for locale-aware formatting, or a custom pattern (e.g. "yyyy-MM-dd"). When {@code null},
     * defaults to "medium".<br>
     * Examples: "{page.date.style('long')}", "{page.date.style('yyyy, MMM dd')}".
     */
    @TemplateExtension(matchName = "style")
    public static String dateStyle(ZonedDateTime date, Object styleOrFormat,
            @TemplateAttribute(TemplateInstance.LOCALE) Object locale) {
        Locale loc = resolveLocale(locale);
        String style = styleOrFormat == null || styleOrFormat.toString().isEmpty() ? "medium" : styleOrFormat.toString();
        return switch (style.toLowerCase()) {
            case "short" -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(loc));
            case "medium" -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(loc));
            case "long" -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(loc));
            case "full" -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(loc));
            default -> date.format(DateTimeFormatter.ofPattern(style, loc));
        };
    }

    /**
     * Returns a short date string (e.g. "Mar 15, 2024"), locale-aware.<br>
     * Example: "{page.date.shortDate}".
     */
    public static String shortDate(ZonedDateTime date,
            @TemplateAttribute(TemplateInstance.LOCALE) Object locale) {
        return date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(resolveLocale(locale)));
    }

    /**
     * Returns a long date string (e.g. "March 15, 2024"), locale-aware.<br>
     * Example: "{page.date.longDate}".
     */
    public static String longDate(ZonedDateTime date,
            @TemplateAttribute(TemplateInstance.LOCALE) Object locale) {
        return date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(resolveLocale(locale)));
    }

    /**
     * Returns a short time string (e.g. "10:30 AM"), locale-aware.<br>
     * Example: "{page.date.shortTime}".
     */
    public static String shortTime(ZonedDateTime date,
            @TemplateAttribute(TemplateInstance.LOCALE) Object locale) {
        return date.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(resolveLocale(locale)));
    }

    /**
     * Returns a long time string (e.g. "10:30:00 AM CET"), locale-aware.<br>
     * Example: "{page.date.longTime}".
     */
    public static String longTime(ZonedDateTime date,
            @TemplateAttribute(TemplateInstance.LOCALE) Object locale) {
        return date.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.LONG).withLocale(resolveLocale(locale)));
    }

    /**
     * Returns a short date-time string (e.g. "Mar 15, 2024, 10:30 AM"), locale-aware.<br>
     * Example: "{page.date.short}".
     */
    @TemplateExtension(matchName = "short")
    public static String shortDateTime(ZonedDateTime date,
            @TemplateAttribute(TemplateInstance.LOCALE) Object locale) {
        return date.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                .withLocale(resolveLocale(locale)));
    }

    /**
     * Returns a long date-time string (e.g. "March 15, 2024, 10:30:00 AM CET"), locale-aware.<br>
     * Example: "{page.date.long}".
     */
    @TemplateExtension(matchName = "long")
    public static String longDateTime(ZonedDateTime date,
            @TemplateAttribute(TemplateInstance.LOCALE) Object locale) {
        return date.format(
                DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG).withLocale(resolveLocale(locale)));
    }

    /**
     * Returns an RFC 822 date-time string (e.g. "Fri, 15 Mar 2024 10:30:00 +0100"),
     * always in English as required by the RFC spec. Used for RSS feeds.<br>
     * Example: "{page.date.rfc822}".
     */
    public static String rfc822(ZonedDateTime date) {
        return date.format(RFC_822);
    }

    private static Locale resolveLocale(Object locale) {
        if (locale instanceof Locale l) {
            return l;
        }
        if (locale instanceof String s && !s.isEmpty()) {
            return Locale.forLanguageTag(s);
        }
        return Locale.getDefault();
    }

    private static long ceilDiv(long x, long y) {
        final long q = x / y;
        // if the signs are the same and modulo not zero, round up
        if ((x ^ y) >= 0 && (q * y != x)) {
            return q + 1;
        }
        return q;
    }
}
