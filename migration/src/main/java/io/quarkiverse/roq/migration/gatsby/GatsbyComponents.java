package io.quarkiverse.roq.migration.gatsby;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.quarkiverse.roq.migration.FrontMatter;
import io.quarkiverse.roq.migration.engine.MigrationException;
import io.quarkiverse.roq.migration.engine.SourceSite;
import io.quarkiverse.roq.migration.react.ImageSize;
import io.quarkiverse.roq.migration.react.JsxToQuteConverter;
import io.quarkiverse.roq.migration.react.ReactComponent;

/**
 * The React components and pages of a Gatsby site, read during the analyze stage: what kind of component each is,
 * which could be converted to Qute partials and Roq pages, and how the site's layout uses them.
 *
 * @param outcomes what happened to each component and page, by file, in file order
 * @param rootLayout the component pages render their content in, e.g. {@code site/src/components/layout.js}; null
 *        if there is none; when it is converted, it is the site's main layout
 * @param before when the root layout is not converted, the includes of converted components it renders before its
 *        content
 * @param after the includes it renders after its content
 * @param guessedFields the fields of the listed pages that converted components use, by component file, which a
 *        plugin or gatsby-node.js set, and whose Roq equivalent is a guess
 */
record GatsbyComponents(Map<String, Outcome> outcomes, String rootLayout, List<JsxToQuteConverter.Include> before,
        List<JsxToQuteConverter.Include> after, Map<String, Set<String>> guessedFields) {

    /**
     * @param page true for a page in src/pages/, false for a component
     * @param template the template it was converted to, e.g. {@code partials/header}, {@code layouts/main} for the
     *        root layout, or {@code index.html} in {@code content/} for a page; null if it was not
     * @param converted the conversion of a component; null if it was not converted, or for a page
     * @param convertedPage the conversion of a page; null if it was not converted, or for a component
     * @param reason why it was not converted; null if it was, or for the pages Roq renders itself
     * @param headOf for a component pages only render in their {@code Head}, which Roq's {@code {#seo}} replaces,
     *        those pages; null for the others
     */
    record Outcome(ReactComponent component, boolean page, String template, JsxToQuteConverter.Converted converted,
            JsxToQuteConverter.ConvertedPage convertedPage, String reason, Set<String> headOf) {

        boolean isConverted() {
            return converted != null || convertedPage != null;
        }

        /**
         * @return true if the site still needs what it renders: it was not converted, and Roq does not replace it
         */
        boolean needsPorting() {
            return !isConverted() && headOf == null;
        }

        boolean icons() {
            return converted != null ? converted.icons() : convertedPage != null && convertedPage.icons();
        }

        boolean images() {
            return converted != null ? converted.images() : convertedPage != null && convertedPage.images();
        }

        List<String> missingFiles() {
            return converted != null ? converted.missingFiles()
                    : convertedPage != null ? convertedPage.missingFiles() : List.of();
        }

        String css() {
            return converted != null ? converted.css() : convertedPage != null ? convertedPage.css() : "";
        }
    }

    static final List<String> EXTENSIONS = List.of(".js", ".jsx", ".tsx", ".ts");
    static final String MAIN_LAYOUT = "layouts/main";
    static final String INDEX_PAGE = "index.html";
    /**
     * A File System Route page for each Markdown page, e.g. {@code {MarkdownRemark.fields__slug}.js}, which serves the
     * pages at that field.
     */
    static final Pattern MARKDOWN_ROUTE = Pattern.compile("\\{markdownRemark\\.(\\w+)}\\.(jsx?|tsx?)",
            Pattern.CASE_INSENSITIVE);
    static final Pattern FRONT_MATTER_FIELD = Pattern.compile("frontmatter\\.(\\w+)");
    static final Pattern JSX_ROOT = Pattern.compile("<([A-Z][\\w.]*)");
    static final Pattern FRONT_MATTER_ENTRY = Pattern.compile("([\\w-]+):[ \\t]*(\\S.*)");
    /**
     * Gatsby's Markdown pages are the Markdown files of a Roq site.
     */
    static final JsxToQuteConverter.PageList MARKDOWN_PAGES = new JsxToQuteConverter.PageList("site.pages",
            "%s.source.markup == 'markdown'");

    static GatsbyComponents read(SourceSite source, GatsbyProject project) throws MigrationException {
        Map<String, ReactComponent> components = new LinkedHashMap<>();
        for (String file : source.files(project.path("src"))) {
            if (GatsbyProject.isReactSource(Path.of(file))) {
                components.put(file, ReactComponent.read(file, source.readString(file)));
            }
        }
        return new Reader(source, project, components).read();
    }

    /**
     * @return true if the root layout was converted to the site's main layout
     */
    boolean layoutConverted() {
        return rootLayout != null && outcomes.get(rootLayout).converted() != null;
    }

    /**
     * @return true if a converted component has Gatsby images, which need Gatsby's image CSS
     */
    boolean usesImages() {
        return outcomes.values().stream().anyMatch(Outcome::images);
    }

    /**
     * @return true if a converted component uses Font Awesome icons
     */
    boolean usesIcons() {
        return outcomes.values().stream().anyMatch(Outcome::icons);
    }

    /**
     * @return the converted page shown at {@code /}, from {@code src/pages/index.js}; null if there is none
     */
    Outcome indexPage() {
        return outcomes.values().stream().filter(o -> o.convertedPage() != null && INDEX_PAGE.equals(o.template()))
                .findFirst().orElse(null);
    }

    /**
     * @return the CSS of the converted components' styled-components
     */
    String css() {
        StringBuilder css = new StringBuilder();
        outcomes.values().stream().filter(o -> !o.css().isEmpty())
                .forEach(o -> css.append(css.isEmpty() ? "" : "\n").append("/* ").append(o.component().file())
                        .append(" */\n").append(o.css()));
        return css.toString();
    }

    private static final class Reader implements JsxToQuteConverter.Context {
        private final SourceSite source;
        private final GatsbyProject project;
        private final Map<String, ReactComponent> components;
        private final Map<String, Outcome> outcomes = new LinkedHashMap<>();
        private final Set<String> converting = new HashSet<>();
        private final Map<String, Set<String>> guessedFields = new LinkedHashMap<>();
        private String rootLayout;
        private String pagePath;
        private Map<String, Set<String>> headOnly;
        private List<MarkdownPage> markdownPages;

        Reader(SourceSite source, GatsbyProject project, Map<String, ReactComponent> components) {
            this.source = source;
            this.project = project;
            this.components = components;
        }

        GatsbyComponents read() {
            rootLayout = rootLayout();
            pagePath = pagePath();
            headOnly = headOnly();
            for (String file : components.keySet()) {
                outcome(file);
            }
            boolean layoutConverted = rootLayout != null && outcomes.get(rootLayout).converted() != null;
            List<List<JsxToQuteConverter.Include>> around = rootLayout == null || layoutConverted
                    ? List.of(List.of(), List.of())
                    : JsxToQuteConverter.includesAround(components.get(rootLayout), this);
            Map<String, Outcome> sorted = new LinkedHashMap<>();
            components.keySet().forEach(file -> sorted.put(file, outcomes.get(file)));
            Map<String, Set<String>> guessed = new LinkedHashMap<>();
            guessedFields.forEach((file, fields) -> {
                if (outcomes.get(file).isConverted()) {
                    guessed.put(file, fields);
                }
            });
            return new GatsbyComponents(sorted, rootLayout, around.get(0), around.get(1), guessed);
        }

        private Outcome outcome(String file) {
            Outcome done = outcomes.get(file);
            if (done != null) {
                return done;
            }
            ReactComponent component = components.get(file);
            boolean page = file.startsWith(project.path("src/pages/"));
            Outcome outcome;
            if (page && file.substring(file.lastIndexOf('/') + 1).startsWith("{")) {
                // A File System Route, which Roq's page layout replaces
                outcome = new Outcome(component, true, null, null, null, null, null);
            } else if (headOnly.containsKey(file)) {
                outcome = new Outcome(component, false, null, null, null, null, headOnly.get(file));
            } else if (page) {
                Outcome result;
                try {
                    JsxToQuteConverter.ConvertedPage converted = JsxToQuteConverter.convertPage(component, this);
                    result = new Outcome(component, true, contentPage(file), null, converted, null, null);
                } catch (JsxToQuteConverter.Unsupported e) {
                    result = new Outcome(component, true, null, null, null, e.getMessage(), null);
                }
                outcome = result;
            } else if (!converting.add(file)) {
                return null; // Components that include each other
            } else {
                Outcome result;
                try {
                    boolean layout = file.equals(rootLayout);
                    JsxToQuteConverter.Converted converted = layout ? JsxToQuteConverter.convertLayout(component, this)
                            : JsxToQuteConverter.convert(component, this);
                    String template = layout ? MAIN_LAYOUT : "partials/" + baseName(file);
                    result = new Outcome(component, false, template, converted, null, null, null);
                } catch (JsxToQuteConverter.Unsupported e) {
                    result = new Outcome(component, false, null, null, null, e.getMessage(), null);
                }
                outcome = result;
            }
            outcomes.put(file, outcome);
            return outcome;
        }

        @Override
        public String templateFor(ReactComponent component, ReactComponent.Import imported) {
            String file = resolve(component.file(), imported.from());
            if (file == null) {
                return null;
            }
            Outcome outcome = outcome(file);
            return outcome == null ? null : outcome.template();
        }

        @Override
        public String imageUrl(ReactComponent component, String src) {
            String image = image(component, src);
            return image == null ? null
                    : "site.url('images/" + image.substring(project.imageSource().length() + 1) + "')";
        }

        @Override
        public ImageSize imageSize(ReactComponent component, String src) {
            String image = image(component, src);
            try {
                return image == null || !source.isFile(image) ? null : ImageSize.of(image, source.readBytes(image));
            } catch (MigrationException e) {
                return null;
            }
        }

        /**
         * @return the image file a StaticImage shows, in the site's image source; null if it is not one
         */
        private String image(ReactComponent component, String src) {
            if (project.imageSource() == null || src.contains("://")) {
                return null;
            }
            String image = GatsbyProject.normalise(parent(component.file()) + "/" + src);
            return image == null || !image.startsWith(project.imageSource() + "/") ? null : image;
        }

        @Override
        public JsxToQuteConverter.PageList pageList(String query) {
            return query.equals("allMarkdownRemark") ? MARKDOWN_PAGES : null;
        }

        @Override
        public String pageField(ReactComponent component, String page, String field) {
            if (field.equals(pagePath)) {
                // The Markdown route serves each page at this field, as Roq does at its slugified file name
                return page + ".baseFileName.slugify(true)";
            }
            Matcher frontMatter = FRONT_MATTER_FIELD.matcher(field);
            if (frontMatter.matches()) {
                return page + ".data." + frontMatter.group(1) + " ?: ''";
            }
            if (field.equals("fields.title")) {
                // Set by the site, usually from the front matter title, or the file name when there is none
                guessedFields.computeIfAbsent(component.file(), f -> new TreeSet<>()).add(field);
                return page + ".data.title ?: " + page + ".baseFileName.replace('-', ' ')";
            }
            return switch (field) {
                case "id" -> page + ".id";
                default -> null;
            };
        }

        @Override
        public boolean isPagePath(String field) {
            return field.equals(pagePath);
        }

        /**
         * Gatsby serves the files in the project's {@code static/} at the site's root.
         */
        @Override
        public boolean isMissingFile(String path) {
            return path.startsWith("/") && !path.startsWith("//") && !source.exists(project.path("static") + path);
        }

        @Override
        public boolean isPageHtml(String field) {
            return field.equals("html");
        }

        @Override
        public String layoutFor(ReactComponent component, ReactComponent.Import imported) {
            String file = resolve(component.file(), imported.from());
            if (file == null || !file.equals(rootLayout)) {
                return null;
            }
            Outcome layout = outcome(file);
            return layout != null && layout.converted() != null ? MAIN_LAYOUT.substring("layouts/".length()) : null;
        }

        /**
         * Finds the Markdown page a page query picks, from the fields that Gatsby's Markdown pages have in Roq too:
         * the field the Markdown route serves the pages at, and the front matter.
         */
        @Override
        public String queriedPage(ReactComponent component, String query, Map<String, String> equalities) {
            if (!query.equals("markdownRemark")) {
                return null;
            }
            List<MarkdownPage> matching = new ArrayList<>();
            for (MarkdownPage page : markdownPages()) {
                boolean matches = true;
                for (Map.Entry<String, String> equality : equalities.entrySet()) {
                    Matcher frontMatter = FRONT_MATTER_FIELD.matcher(equality.getKey());
                    String value = equality.getKey().equals(pagePath) ? page.slug()
                            : frontMatter.matches() ? page.frontMatter().get(frontMatter.group(1)) : null;
                    if (value == null && !frontMatter.matches()) {
                        return null; // A field Roq has no equivalent for
                    }
                    matches &= equality.getValue().replaceAll("^/|/$", "").equals(value);
                }
                if (matches) {
                    matching.add(page);
                }
            }
            return matching.size() == 1 ? "site.page('" + matching.get(0).contentPath() + "')" : null;
        }

        /**
         * @param contentPath where the page is in {@code content/}, e.g. {@code Home.md}
         * @param slug where Roq serves it, without slashes, e.g. {@code home}
         */
        private record MarkdownPage(String contentPath, String slug, Map<String, String> frontMatter) {
        }

        private List<MarkdownPage> markdownPages() {
            if (markdownPages != null) {
                return markdownPages;
            }
            markdownPages = new ArrayList<>();
            for (String sourceDir : project.markdownSources()) {
                List<String> files;
                try {
                    files = source.files(sourceDir);
                } catch (MigrationException e) {
                    continue;
                }
                for (String file : files) {
                    if (!GatsbyProject.MARKDOWN.matcher(file).matches()) {
                        continue;
                    }
                    Map<String, String> frontMatter = new LinkedHashMap<>();
                    try {
                        FrontMatter.block(source.readString(file)).lines().map(FRONT_MATTER_ENTRY::matcher)
                                .filter(Matcher::matches)
                                .forEach(m -> frontMatter.put(m.group(1),
                                        m.group(2).strip().replaceAll("^([\"'])(.*)\\1$", "$2")));
                    } catch (MigrationException e) {
                        continue;
                    }
                    String contentPath = project.contentPath(sourceDir, file);
                    String slug = frontMatter.containsKey("slug") ? frontMatter.get("slug").replaceAll("^/|/$", "")
                            : frontMatter.containsKey("path") ? frontMatter.get("path").replaceAll("^/|/$", "")
                                    : slugPath(contentPath);
                    markdownPages.add(new MarkdownPage(contentPath, slug, frontMatter));
                }
            }
            return markdownPages;
        }

        /**
         * @return where Roq serves a page with {@code site.page-link=/:path/}, e.g. {@code docs/getting-started} for
         *         {@code docs/Getting Started.md}
         */
        private static String slugPath(String contentPath) {
            return Stream.of(contentPath.replaceAll("\\.[^./]+$", "").split("/")).map(GatsbyMigrator::slugify)
                    .collect(Collectors.joining("/"));
        }

        /**
         * @return where a page in {@code src/pages/} goes in {@code content/}, as Gatsby serves it: {@code index.js}
         *         is {@code index.html}, {@code about.js} is {@code about.html}
         */
        private String contentPage(String file) {
            return file.substring(project.path("src/pages/").length()).replaceAll("\\.[^.]+$", "") + ".html";
        }

        /**
         * @return the field the Markdown route serves pages at, e.g. {@code fields.slug}; null if there is no route
         */
        private String pagePath() {
            for (String file : components.keySet()) {
                Matcher route = MARKDOWN_ROUTE.matcher(file.substring(file.lastIndexOf('/') + 1));
                if (file.startsWith(project.path("src/pages/")) && route.matches()) {
                    return route.group(1).replace("__", ".");
                }
            }
            return null;
        }

        /**
         * @return the components that pages only render in their {@code Head}, with those pages: Gatsby renders a
         *         page's head with it, which Roq does for every page with {@code {#seo}} in its layout
         */
        private Map<String, Set<String>> headOnly() {
            Map<String, Set<String>> renderedInHead = new LinkedHashMap<>();
            for (ReactComponent page : components.values()) {
                Matcher root = page.head() == null ? null : JSX_ROOT.matcher(page.head());
                if (!page.file().startsWith(project.path("src/pages/")) || root == null || !root.lookingAt()) {
                    continue;
                }
                ReactComponent.Import imported = page.imports().get(root.group(1));
                String file = imported != null && imported.isLocal() ? resolve(page.file(), imported.from()) : null;
                if (file != null && !usesFrom(page, file) && onlyTitleAndMeta(components.get(file))) {
                    renderedInHead.computeIfAbsent(file, f -> new TreeSet<>()).add(page.file());
                }
            }
            Map<String, Set<String>> importers = importers();
            Map<String, Set<String>> headOnly = new LinkedHashMap<>();
            renderedInHead.forEach((file, pages) -> {
                if (pages.equals(importers.get(file))) {
                    headOnly.put(file, pages);
                }
            });
            return headOnly;
        }

        /**
         * @return true if the JSX of the page renders anything it imports from the file, not just in its Head
         */
        private boolean usesFrom(ReactComponent page, String file) {
            if (page.jsx() == null) {
                return false;
            }
            for (Map.Entry<String, ReactComponent.Import> entry : page.imports().entrySet()) {
                ReactComponent.Import imported = entry.getValue();
                if (imported.isLocal() && file.equals(resolve(page.file(), imported.from()))
                        && Pattern.compile("<" + Pattern.quote(entry.getKey()) + "\\b").matcher(page.jsx()).find()) {
                    return true;
                }
            }
            return false;
        }

        /**
         * @return true if the component renders only a title and meta tags, which Roq's {@code {#seo}} replaces
         */
        private static boolean onlyTitleAndMeta(ReactComponent component) {
            if (component == null || component.jsx() == null || component.jsx().contains("{children}")) {
                return false;
            }
            Matcher tags = Pattern.compile("</?([A-Za-z][\\w.]*)").matcher(component.jsx());
            boolean any = false;
            while (tags.find()) {
                any = true;
                if (!Set.of("title", "meta", "Helmet").contains(tags.group(1))) {
                    return false;
                }
            }
            return any;
        }

        /**
         * @return the components and pages that import each component
         */
        private Map<String, Set<String>> importers() {
            Map<String, Set<String>> importers = new LinkedHashMap<>();
            for (ReactComponent component : components.values()) {
                for (ReactComponent.Import imported : component.imports().values()) {
                    String file = imported.isLocal() ? resolve(component.file(), imported.from()) : null;
                    if (file != null && !file.equals(component.file())) {
                        importers.computeIfAbsent(file, f -> new TreeSet<>()).add(component.file());
                    }
                }
            }
            return importers;
        }

        /**
         * @return the component that renders {children} and that most pages use
         */
        private String rootLayout() {
            String best = null;
            int bestUses = 0;
            for (ReactComponent component : components.values()) {
                if (component.jsx() == null || !component.jsx().contains("{children}")
                        || component.file().startsWith(project.path("src/pages/"))) {
                    continue;
                }
                int uses = 0;
                for (ReactComponent page : components.values()) {
                    if (page.file().startsWith(project.path("src/pages/")) && page.imports().values().stream()
                            .anyMatch(i -> i.isLocal() && component.file().equals(resolve(page.file(), i.from())))) {
                        uses++;
                    }
                }
                if (uses > bestUses) {
                    best = component.file();
                    bestUses = uses;
                }
            }
            return best;
        }

        /**
         * @return the component file an import names, e.g. {@code ./header} from {@code src/components/layout.js}
         *         is {@code src/components/header.js}; null if it is not one of the components
         */
        private String resolve(String from, String module) {
            String base = GatsbyProject.normalise(parent(from) + "/" + module);
            if (base == null) {
                return null;
            }
            List<String> candidates = new ArrayList<>(List.of(base));
            for (String extension : EXTENSIONS) {
                candidates.add(base + extension);
                candidates.add(base + "/index" + extension);
            }
            return candidates.stream().filter(components::containsKey).findFirst().orElse(null);
        }

        private static String parent(String file) {
            int slash = file.lastIndexOf('/');
            return slash < 0 ? "." : file.substring(0, slash);
        }

        private static String baseName(String file) {
            return file.substring(file.lastIndexOf('/') + 1).replaceAll("\\.[^.]+$", "");
        }
    }
}
