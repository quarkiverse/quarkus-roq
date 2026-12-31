package io.quarkiverse.roq.migration.hugo;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.quarkiverse.roq.migration.SiteFiles;

/**
 * Converts the shortcodes that Hugo ships with, in the Markdown of one page.
 * <p>
 * {@code ref} and {@code relref} become the URL of the page that Roq looks up by its source path, so the link follows
 * the page when its URL changes. {@code youtube}, {@code vimeo} and {@code figure} become HTML, and a {@code highlight}
 * block a fenced code block. The shortcodes of the theme and the arguments that are not converted are left as they are
 * and listed, so that nothing is guessed. Shortcodes in code are left alone, and Hugo's notation for showing a
 * shortcode as text, a slash and a star inside the delimiters, is unescaped as Hugo does.
 */

final class HugoShortcodes {

    private static final String ARGUMENTS = "(?:\"(?:[^\"\\\\]|\\\\.)*+\"|`[^`]*+`|[^\"`%s])*+";
    private static final Pattern SHORTCODE = Pattern.compile(
            "\\{\\{<\\s*/\\*(?<ca>.*?)\\*/\\s*>\\}\\}|\\{\\{%\\s*/\\*(?<cp>.*?)\\*/\\s*%\\}\\}"
                    + "|\\{\\{<\\s*(?<ac>/?)(?<an>[A-Za-z][\\w./-]*+)(?<aa>" + ARGUMENTS.formatted(">") + ")>\\}\\}"
                    + "|\\{\\{%\\s*(?<pc>/?)(?<pn>[A-Za-z][\\w./-]*+)(?<pa>" + ARGUMENTS.formatted("%") + ")%\\}\\}");
    private static final Pattern ARGUMENT = Pattern
            .compile("(?:(?<key>[A-Za-z]\\w*)=)?(?:\"(?<dq>(?:[^\"\\\\]|\\\\.)*+)\"|`(?<bq>[^`]*+)`|(?<raw>[^\\s\"`]++))");
    private static final Pattern HIGHLIGHT_OPEN = Pattern
            .compile("\\s*\\{\\{[<%]\\s*highlight\\s++([\\w+-]++)(?:\\s++(?:\"([^\"]*+)\"|`([^`]*+)`))?\\s*[>%]\\}\\}\\s*");
    private static final Pattern HIGHLIGHT_CLOSE = Pattern.compile("\\s*\\{\\{[<%]\\s*/highlight\\s*[>%]\\}\\}\\s*");
    private static final Pattern PAGE_EXTENSION = Pattern.compile(
            "\\.(?:md|markdown|mdown|html|htm|adoc|asciidoc|org|rst|pandoc)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LANGUAGE_SUFFIX = Pattern.compile("\\.[a-z]{2,3}(?:-[a-z0-9]+)?$");
    private static final Pattern VIDEO_ID = Pattern.compile("[\\w-]+");

    private final String page;
    private final PageIndex pages;
    private final Set<String> unsupported = new LinkedHashSet<>();
    private final List<String> notes = new ArrayList<>();

    HugoShortcodes(String page, PageIndex pages) {
        this.page = page;
        this.pages = pages;
    }

    /**
     * @return a converter that finds no page, for a body that has no place in a site
     */
    static HugoShortcodes standalone() {
        return new HugoShortcodes("", PageIndex.EMPTY);
    }

    /**
     * @return the names of the shortcodes that were left as they are
     */
    Set<String> unsupported() {
        return unsupported;
    }

    /**
     * @return what was left as it is in a shortcode that Hugo ships with, and why
     */
    List<String> notes() {
        return notes;
    }

    /**
     * @return the fence that replaces a {@code highlight} shortcode alone on its line, or null
     */
    String opensHighlight(String line) {
        Matcher open = HIGHLIGHT_OPEN.matcher(line);
        if (!open.matches()) {
            return null;
        }
        if (open.group(2) != null || open.group(3) != null) {
            notes.add("highlight options such as linenos and hl_Lines are not converted and were dropped");
        }
        return "```" + open.group(1);
    }

    boolean closesHighlight(String line) {
        return HIGHLIGHT_CLOSE.matcher(line).matches();
    }

    /**
     * Converts the shortcodes in a line of Markdown and escapes the braces Qute would read around them.
     *
     * @param code whether the line is in a code block, where only the comment notation is unescaped
     */
    String convert(String line, boolean code) {
        Matcher m = SHORTCODE.matcher(line);
        StringBuilder out = new StringBuilder();
        int from = 0;
        while (m.find()) {
            out.append(HugoQuteSyntax.escape(line.substring(from, m.start())));
            from = m.end();
            out.append(replacement(m, code));
        }
        return out.append(HugoQuteSyntax.escape(line.substring(from))).toString();
    }

    private String replacement(Matcher m, boolean code) {
        if (m.group("ca") != null) {
            return "{{<" + m.group("ca") + ">}}";
        }
        if (m.group("cp") != null) {
            return "{{%" + m.group("cp") + "%}}";
        }
        String original = HugoQuteSyntax.escape(m.group());
        if (code) {
            return original;
        }
        boolean angle = m.group("an") != null;
        String name = angle ? m.group("an") : m.group("pn");
        boolean closing = !(angle ? m.group("ac") : m.group("pc")).isEmpty();
        String converted = closing ? null : convert(name, arguments(angle ? m.group("aa") : m.group("pa")));
        if (converted != null) {
            return converted;
        }
        if (!HANDLED.contains(name)) {
            unsupported.add(name);
        }
        return original;
    }

    private static final Set<String> HANDLED = Set.of("ref", "relref", "youtube", "vimeo", "figure", "highlight");

    private String convert(String name, Arguments args) {
        return switch (name) {
            case "ref", "relref" -> ref(name, args);
            case "youtube" ->
                video(name, args, "https://www.youtube.com/embed/", "YouTube video", Set.of("id", "start", "end", "title"));
            case "vimeo" -> video(name, args, "https://player.vimeo.com/video/", null, Set.of("id", "title"));
            case "figure" -> figure(args);
            case "highlight" -> note("highlight is converted only when it is alone on its line");
            default -> null;
        };
    }

    private String ref(String name, Arguments args) {
        String reference = args.positional.size() == 1 && args.named.isEmpty() ? args.positional.get(0)
                : args.named.get("path");
        if (reference == null || args.named.keySet().stream().anyMatch(key -> !key.equals("path"))) {
            return note(name + " with lang or outputFormat is not converted");
        }
        String fragment = "";
        int hash = reference.indexOf('#');
        if (hash >= 0) {
            fragment = reference.substring(hash);
            reference = reference.substring(0, hash);
        }
        String source = pages.resolve(page, reference);
        if (source == null || source.indexOf('\'') >= 0 || source.indexOf('\\') >= 0) {
            return note(name + " \"" + reference + "\" does not name a page of the migrated site");
        }
        return "{=site.page('" + source + "').url}" + fragment;
    }

    private String video(String name, Arguments args, String embed, String defaultTitle, Set<String> known) {
        Map<String, String> values = new HashMap<>(args.named);
        if (args.positional.size() == 1 && args.named.isEmpty()) {
            values.put("id", args.positional.get(0));
        } else if (!args.positional.isEmpty()) {
            return note(name + " with these arguments is not converted");
        }
        String id = values.get("id");
        if (id == null || !VIDEO_ID.matcher(id).matches() || !known.containsAll(values.keySet())
                || !digits(values.get("start")) || !digits(values.get("end"))) {
            return note(name + " with these arguments is not converted");
        }
        StringBuilder src = new StringBuilder(embed).append(id);
        String separator = "?";
        for (String key : List.of("start", "end")) {
            if (values.containsKey(key)) {
                src.append(separator).append(key).append('=').append(values.get(key));
                separator = "&";
            }
        }
        String title = values.getOrDefault("title", defaultTitle);
        return HugoQuteSyntax.escape("<div style=\"position: relative; padding-bottom: 56.25%; height: 0; overflow: hidden;\">"
                + "<iframe src=\"" + src
                + "\" style=\"position: absolute; top: 0; left: 0; width: 100%; height: 100%; border: 0;\""
                + " allowfullscreen" + (title != null ? " title=\"" + html(title) + "\"" : "") + "></iframe></div>");
    }

    private String figure(Arguments args) {
        Set<String> known = Set.of("src", "alt", "caption", "link", "title", "class", "width", "height");
        String src = args.named.get("src");
        if (!args.positional.isEmpty() || src == null || !known.containsAll(args.named.keySet())
                || !digits(args.named.get("width")) || !digits(args.named.get("height"))) {
            return note("figure with these arguments is not converted");
        }
        StringBuilder img = new StringBuilder("<img src=\"").append(html(src)).append('"');
        for (String key : List.of("alt", "width", "height")) {
            if (args.named.containsKey(key)) {
                img.append(' ').append(key).append("=\"").append(html(args.named.get(key))).append('"');
            }
        }
        img.append('>');
        String link = args.named.get("link");
        String image = link != null ? "<a href=\"" + html(link) + "\">" + img + "</a>" : img.toString();
        String clazz = args.named.containsKey("class") ? " class=\"" + html(args.named.get("class")) + "\"" : "";
        String title = args.named.containsKey("title") ? "<h4>" + html(args.named.get("title")) + "</h4>" : "";
        String caption = args.named.containsKey("caption") ? html(args.named.get("caption")) : "";
        String figcaption = title.isEmpty() && caption.isEmpty() ? "" : "<figcaption>" + title + caption + "</figcaption>";
        return HugoQuteSyntax.escape("<figure" + clazz + ">" + image + figcaption + "</figure>");
    }

    private String note(String note) {
        notes.add(note);
        return null;
    }

    private static boolean digits(String value) {
        return value == null || value.matches("\\d+");
    }

    private static String html(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static Arguments arguments(String text) {
        Arguments args = new Arguments();
        Matcher m = ARGUMENT.matcher(text);
        while (m.find()) {
            String value = m.group("dq") != null ? m.group("dq").replaceAll("\\\\(.)", "$1")
                    : m.group("bq") != null ? m.group("bq") : m.group("raw");
            if (m.group("key") != null) {
                args.named.put(m.group("key"), value);
            } else {
                args.positional.add(value);
            }
        }
        return args;
    }

    private static final class Arguments {
        final List<String> positional = new ArrayList<>();
        final Map<String, String> named = new HashMap<>();
    }

    /**
     * The pages of the migrated site by the logical path Hugo gives them: the path without the extension, the language
     * suffix and the {@code index} file name, in lower case.
     */
    static final class PageIndex {

        static final PageIndex EMPTY = new PageIndex(Map.of());

        private final Map<String, String> sources;

        private PageIndex(Map<String, String> sources) {
            this.sources = sources;
        }

        static PageIndex of(Path content) throws IOException {
            Map<String, String> sources = new HashMap<>();
            for (Path file : SiteFiles.files(content, p -> PAGE_EXTENSION.matcher(p.getFileName().toString()).find())) {
                String source = SiteFiles.relativePath(content, file);
                sources.putIfAbsent(logical(source), source);
            }
            return new PageIndex(sources);
        }

        /**
         * Finds a page as Hugo's {@code ref} does: from the content directory for a path that starts with a slash, else
         * from the folder of the current page, then from the content directory, then by file name alone.
         *
         * @return the source path of the page, or null
         */
        String resolve(String from, String reference) {
            String path = reference.strip();
            if (path.isEmpty()) {
                return null;
            }
            boolean hasExtension = PAGE_EXTENSION.matcher(path).find();
            String directory = from.contains("/") ? from.substring(0, from.lastIndexOf('/')) : "";
            List<String> candidates = new ArrayList<>();
            if (path.startsWith("/")) {
                candidates.add(path);
            } else if (hasExtension && (path.startsWith("../") || path.startsWith("./"))) {
                candidates.add(directory + "/" + path);
            } else {
                String logical = logical(from);
                candidates.add(parent(logical) + "/" + path);
                if (from.substring(from.lastIndexOf('/') + 1).startsWith("index.")) {
                    candidates.add(logical + "/" + path);
                }
                if (!path.startsWith(".")) {
                    candidates.add("/" + path);
                }
            }
            for (String candidate : candidates) {
                String found = sources.get(logical(candidate));
                if (found != null) {
                    return found;
                }
            }
            return path.contains("/") ? null : byName(logical(path));
        }

        private String byName(String name) {
            String found = null;
            for (Map.Entry<String, String> page : sources.entrySet()) {
                if (page.getKey().equals(name) || page.getKey().endsWith("/" + name)) {
                    if (found != null) {
                        return null;
                    }
                    found = page.getValue();
                }
            }
            return found;
        }

        private static String parent(String logical) {
            int slash = logical.lastIndexOf('/');
            return slash < 0 ? "" : logical.substring(0, slash);
        }

        private static String logical(String path) {
            String text = PAGE_EXTENSION.matcher(path.toLowerCase(Locale.ROOT).replace(' ', '-')).replaceFirst("");
            text = LANGUAGE_SUFFIX.matcher(text).replaceFirst("");
            List<String> segments = new ArrayList<>();
            for (String segment : text.split("/")) {
                if (segment.equals("..")) {
                    if (!segments.isEmpty()) {
                        segments.remove(segments.size() - 1);
                    }
                } else if (!segment.isEmpty() && !segment.equals(".")) {
                    segments.add(segment);
                }
            }
            if (!segments.isEmpty() && (segments.get(segments.size() - 1).equals("index")
                    || segments.get(segments.size() - 1).equals("_index"))) {
                segments.remove(segments.size() - 1);
            }
            return String.join("/", segments);
        }
    }
}
