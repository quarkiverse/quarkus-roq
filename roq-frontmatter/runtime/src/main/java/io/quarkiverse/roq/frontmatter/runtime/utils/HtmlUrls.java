package io.quarkiverse.roq.frontmatter.runtime.utils;

import java.net.URI;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Utilities to make the relative URLs of an HTML fragment absolute.
 */
public final class HtmlUrls {

    // An HTML start tag, quoted attribute values may contain '>'. Escaped markup in code samples
    // (&lt;img src="...") is not matched. Possessive quantifiers avoid backtracking on malformed input.
    private static final Pattern START_TAG_PATTERN = Pattern.compile("<[a-zA-Z](?:[^>\"']++|\"[^\"]*+\"|'[^']*+')*+>");
    // src="...", href='...', poster=... (unquoted value too)
    private static final Pattern URL_ATTRIBUTE_PATTERN = Pattern.compile(
            "(\\s(?:src|href|poster)\\s*=\\s*)(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'=<>`]+))",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SRCSET_ATTRIBUTE_PATTERN = Pattern.compile(
            "(\\ssrcset\\s*=\\s*)(?:\"([^\"]*)\"|'([^']*)')", Pattern.CASE_INSENSITIVE);
    private static final Pattern URI_SCHEME_PATTERN = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:.*", Pattern.DOTALL);

    private HtmlUrls() {
    }

    /**
     * Returns the given HTML with the relative URLs of its {@code src}, {@code srcset}, {@code href}
     * and {@code poster} attributes resolved against the given base URL, the way a browser would on that page.
     * <p>
     * URLs that are already absolute, protocol-relative, fragments or using another scheme (mailto:, data:...) are
     * left as they are. When the base URL is only a path, URLs are resolved to paths from the site root.
     * If the base URL is not usable, the HTML is returned unchanged.
     *
     * @param html the HTML
     * @param baseUrl the absolute URL (or root path) of the page the HTML belongs to
     */
    public static String absolutize(String html, String baseUrl) {
        if (html == null || html.isEmpty() || baseUrl == null || baseUrl.isBlank()) {
            return html;
        }
        final URI base = parseBase(baseUrl.strip());
        if (base == null) {
            return html;
        }
        Matcher tags = START_TAG_PATTERN.matcher(html);
        StringBuilder sb = new StringBuilder(html.length() + 64);
        while (tags.find()) {
            tags.appendReplacement(sb, Matcher.quoteReplacement(absolutizeTag(tags.group(), base)));
        }
        tags.appendTail(sb);
        return sb.toString();
    }

    private static URI parseBase(String baseUrl) {
        try {
            URI base = new URI(baseUrl);
            if (!base.isAbsolute() && !baseUrl.startsWith("/")) {
                return null;
            }
            if (base.isOpaque()) {
                return null;
            }
            // java.net.URI mis-resolves against a base without a path ("https://host" + "a.png")
            if (base.getRawPath() == null || base.getRawPath().isEmpty()) {
                base = new URI(base.getScheme(), base.getRawAuthority(), "/", null, null);
            }
            return base;
        } catch (Exception e) {
            return null;
        }
    }

    private static String absolutizeTag(String tag, URI base) {
        String result = replaceAttributes(tag, URL_ATTRIBUTE_PATTERN, base, false);
        return replaceAttributes(result, SRCSET_ATTRIBUTE_PATTERN, base, true);
    }

    private static String replaceAttributes(String tag, Pattern pattern, URI base, boolean srcset) {
        Matcher m = pattern.matcher(tag);
        StringBuilder sb = null;
        while (m.find()) {
            if (sb == null) {
                sb = new StringBuilder(tag.length() + 64);
            }
            final String quote;
            final String value;
            if (m.group(2) != null) {
                quote = "\"";
                value = m.group(2);
            } else if (m.group(3) != null) {
                quote = "'";
                value = m.group(3);
            } else {
                quote = "";
                value = m.group(4);
            }
            String resolved = srcset ? resolveSrcset(base, value) : resolveUrl(base, value);
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + quote + resolved + quote));
        }
        if (sb == null) {
            return tag;
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String resolveSrcset(URI base, String srcset) {
        StringBuilder sb = new StringBuilder(srcset.length() + 64);
        // candidates are separated by commas followed by whitespace (URLs can contain commas, e.g. data: URLs)
        for (String candidate : srcset.split(",\\s+")) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            String trimmed = candidate.strip();
            int space = trimmed.indexOf(' ');
            if (space < 0) {
                sb.append(resolveUrl(base, trimmed));
            } else {
                sb.append(resolveUrl(base, trimmed.substring(0, space))).append(trimmed.substring(space));
            }
        }
        return sb.toString();
    }

    private static String resolveUrl(URI base, String rawUrl) {
        String url = rawUrl.strip();
        if (url.isEmpty() || url.startsWith("#") || url.startsWith("//") || URI_SCHEME_PATTERN.matcher(url).matches()) {
            return rawUrl;
        }
        try {
            if (url.startsWith("?")) {
                // java.net.URI resolves a query-only reference against the directory, RFC 3986 keeps the path
                String path = base.getRawPath();
                String prefix = base.isAbsolute()
                        ? base.getScheme() + "://" + base.getRawAuthority() + path
                        : path;
                return prefix + url;
            }
            return base.resolve(new URI(url.replace(" ", "%20"))).toString();
        } catch (Exception e) {
            return rawUrl;
        }
    }
}
