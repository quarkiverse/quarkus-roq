package io.quarkiverse.roq.migration.jekyll;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import io.quarkiverse.roq.migration.FrontMatter;
import io.quarkiverse.roq.migration.Yaml;
import tools.jackson.databind.JsonNode;

/**
 * Converts Jekyll frontmatter in content files to Roq equivalents.
 * Handles pagination and permalink transformations.
 */
public class JekyllFrontMatterConverter {

    private static final Pattern PAGINATION_BLOCK = Pattern.compile(
            "^pagination:[ \\t]*\\n([ \\t]+.*\\n)*", Pattern.MULTILINE);

    private static final Pattern PERMALINK_LINE = Pattern.compile("^permalink:[ \\t]*(.*)\\n", Pattern.MULTILINE);

    private static final Pattern NEWURL_LINE = Pattern.compile("^newUrl:[ \\t]*(.*)\\n", Pattern.MULTILINE);

    private static final Pattern FRONT_MATTER_FILE = Pattern.compile("\\.(?:md|markdown|adoc|asciidoc|html)$");
    private static final Pattern EXCERPT_LINE = Pattern.compile("^excerpt:[ \\t]*(.*)\\n", Pattern.MULTILINE);

    /**
     * Run all frontmatter conversions on content files in a project directory.
     */
    public void convertProject(Path projectDir) throws IOException {
        Path contentDir = projectDir.resolve("content");
        if (!Files.isDirectory(contentDir)) {
            return;
        }

        Path configFile = projectDir.resolve("_config.yml");
        JsonNode config = Files.exists(configFile)
                ? Yaml.readTree(JekyllBooleans.rewrite(Files.readString(configFile)))
                : null;

        convertBooleans(projectDir);
        prefixIncludeTargets(contentDir);

        // Merge redirect duplicates in content/ and in pre-move _<collection> dirs
        mergeRedirectDuplicates(contentDir);
        try (Stream<Path> dirs = Files.list(projectDir)) {
            dirs.filter(Files::isDirectory)
                    .filter(p -> p.getFileName().toString().startsWith("_"))
                    .forEach(p -> {
                        try {
                            mergeRedirectDuplicates(p);
                        } catch (IOException e) {
                            System.err.println("Warning: could not deduplicate redirects in " + p + ": " + e.getMessage());
                        }
                    });
        }
        convertPermalinks(contentDir);
        // Also convert permalinks in pre-move _<collection> dirs.
        // Pass the collection name as a path prefix so that e.g. _guides/guides.md
        // compares against "guides/guides" (its post-move path), not just "guides".
        try (Stream<Path> collDirs = Files.list(projectDir)) {
            collDirs.filter(Files::isDirectory)
                    .filter(p -> p.getFileName().toString().startsWith("_"))
                    .filter(p -> !p.getFileName().toString().equals("_posts"))
                    .forEach(p -> {
                        try {
                            String collectionName = p.getFileName().toString().substring(1);
                            convertPermalinks(p, collectionName);
                        } catch (IOException e) {
                            System.err.println("Warning: could not convert permalinks in " + p + ": " + e.getMessage());
                        }
                    });
        }
        convertNewUrlToAliases(contentDir);
        convertExcerpts(contentDir);
        convertPagination(contentDir, config);
    }

    /**
     * Rewrite the YAML 1.1 boolean words ({@code yes/no/on/off}) of front matters and data files to
     * {@code true/false}, which is what Roq reads as a boolean.
     */
    public void convertBooleans(Path projectDir) throws IOException {
        final List<Path> files = new ArrayList<>();
        try (Stream<Path> dirs = Files.list(projectDir)) {
            for (Path dir : dirs.filter(Files::isDirectory).filter(JekyllFrontMatterConverter::isSiteSource).toList()) {
                try (Stream<Path> paths = Files.walk(dir)) {
                    paths.filter(Files::isRegularFile).forEach(files::add);
                }
            }
        }
        for (Path file : files) {
            final String name = file.getFileName().toString();
            final boolean data = name.endsWith(".yml") || name.endsWith(".yaml");
            if (!data && !FRONT_MATTER_FILE.matcher(name).find()) {
                continue;
            }
            final String content = Files.readString(file);
            final String yaml = data ? content : FrontMatter.block(content);
            final String converted = JekyllBooleans.rewrite(yaml);
            if (!converted.equals(yaml)) {
                Files.writeString(file, replaceFrontMatter(content, yaml, converted));
            }
        }
    }

    private static boolean isSiteSource(Path dir) {
        final String name = dir.getFileName().toString();
        return name.equals("content") || name.equals("data") || name.startsWith("_");
    }

    /**
     * Convert Jekyll permalink frontmatter to Roq aliases.
     * If the permalink matches the file's effective path, it's redundant and removed.
     * Otherwise it becomes an alias.
     */
    public void convertPermalinks(Path contentDir) throws IOException {
        convertPermalinks(contentDir, "");
    }

    /**
     * Convert Jekyll permalink frontmatter to Roq aliases.
     *
     * @param pathPrefix prepended to the relative path for comparison — used for
     *        pre-move collection dirs where _foo/bar.md will become content/foo/bar.md
     */
    public void convertPermalinks(Path contentDir, String pathPrefix) throws IOException {
        for (Path file : findContentFiles(contentDir)) {
            String content = Files.readString(file);
            String frontMatter = FrontMatter.block(content);
            Matcher matcher = PERMALINK_LINE.matcher(frontMatter);
            if (!matcher.find()) {
                continue;
            }

            String permalinkValue = matcher.group(1).trim()
                    .replaceAll("^['\"]|['\"]$", "");
            String normalized = permalinkValue.replaceAll("^/|/$", "");

            String relativePathNoExt = stripExtension(
                    contentDir.relativize(file).toString());
            String effectivePath = pathPrefix.isEmpty()
                    ? relativePathNoExt
                    : pathPrefix + "/" + relativePathNoExt;

            String converted;
            if (normalized.equals(effectivePath)) {
                converted = PERMALINK_LINE.matcher(frontMatter).replaceFirst("");
            } else {
                converted = PERMALINK_LINE.matcher(frontMatter)
                        .replaceFirst("link: " + Matcher.quoteReplacement(matcher.group(1)) + "\n");
            }

            Files.writeString(file, replaceFrontMatter(content, frontMatter, converted));
        }
    }

    /**
     * Convert Jekyll redirect {@code newUrl} frontmatter to Roq {@code aliases}.
     * Jekyll redirects use newUrl to specify the target; Roq uses aliases for redirects.
     */
    public void convertNewUrlToAliases(Path contentDir) throws IOException {
        for (Path file : findContentFiles(contentDir)) {
            String content = Files.readString(file);
            String frontMatter = FrontMatter.block(content);
            Matcher matcher = NEWURL_LINE.matcher(frontMatter);
            if (!matcher.find()) {
                continue;
            }

            String newUrlValue = matcher.group(1).trim();
            String converted = NEWURL_LINE.matcher(frontMatter)
                    .replaceFirst("aliases:\n  - " + Matcher.quoteReplacement(newUrlValue) + "\n");
            Files.writeString(file, replaceFrontMatter(content, frontMatter, converted));
        }
    }

    /**
     * Rename Jekyll {@code excerpt} frontmatter to Roq {@code description}.
     * Skips files that already have a {@code description} field.
     */
    public void convertExcerpts(Path contentDir) throws IOException {
        for (Path file : findContentFiles(contentDir)) {
            String content = Files.readString(file);
            String frontMatter = FrontMatter.block(content);
            if (!EXCERPT_LINE.matcher(frontMatter).find()) {
                continue;
            }
            if (Pattern.compile("^description:[ \\t]", Pattern.MULTILINE).matcher(frontMatter).find()) {
                continue;
            }
            String converted = EXCERPT_LINE.matcher(frontMatter).replaceFirst("description: $1\n");
            Files.writeString(file, replaceFrontMatter(content, frontMatter, converted));
        }
    }

    /**
     * Convert Jekyll pagination frontmatter to Roq paginate syntax.
     * Reads collection and per_page from the Jekyll _config.yml pagination block.
     * Derives the link pattern from each page's filename.
     */
    public void convertPagination(Path contentDir, JsonNode config) throws IOException {
        String collection = getPaginationConfig(config, "collection", "posts");
        String size = getPaginationConfig(config, "per_page", "10");

        for (Path file : findContentFiles(contentDir)) {
            String content = Files.readString(file);
            String frontMatter = FrontMatter.block(content);
            if (!PAGINATION_BLOCK.matcher(frontMatter).find()) {
                continue;
            }

            String pageSlug = stripExtension(file.getFileName().toString());
            String replacement = "paginate:\n"
                    + "  collection: " + collection + "\n"
                    + "  size: " + size + "\n"
                    + "  link: " + pageSlug + "/page/:page\n";

            String converted = PAGINATION_BLOCK.matcher(frontMatter).replaceFirst(replacement);
            Files.writeString(file, replaceFrontMatter(content, frontMatter, converted));
        }
    }

    /**
     * Merge duplicate redirect files where both foo.html and foo.md exist.
     * Jekyll redirect collections often have pairs covering both /foo.html and /foo/index.html URLs.
     * In Roq, .md compiles to .html, causing duplicate template errors.
     * Merges the .md permalink into the .html file as a YAML list of aliases, then deletes the .md.
     */
    public void mergeRedirectDuplicates(Path contentDir) throws IOException {
        try (Stream<Path> paths = Files.walk(contentDir)) {
            Map<String, Path> htmlFiles = new HashMap<>();
            paths.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".html"))
                    .forEach(p -> htmlFiles.put(stripExtension(p.getFileName().toString()), p));

            for (Map.Entry<String, Path> entry : htmlFiles.entrySet()) {
                Path mdFile = entry.getValue().getParent().resolve(entry.getKey() + ".md");
                if (!Files.exists(mdFile)) {
                    continue;
                }

                String htmlContent = Files.readString(entry.getValue());
                String mdContent = Files.readString(mdFile);

                String htmlFrontMatter = FrontMatter.block(htmlContent);
                Matcher htmlPermalink = PERMALINK_LINE.matcher(htmlFrontMatter);
                Matcher mdPermalink = PERMALINK_LINE.matcher(FrontMatter.block(mdContent));

                if (!htmlPermalink.find() || !mdPermalink.find()) {
                    continue;
                }

                String htmlPl = htmlPermalink.group(1).trim().replaceAll("^['\"]|['\"]$", "");
                String mdPl = mdPermalink.group(1).trim().replaceAll("^['\"]|['\"]$", "");

                String merged = PERMALINK_LINE.matcher(htmlFrontMatter)
                        .replaceFirst("aliases:\n  - " + htmlPl + "\n  - " + mdPl + "\n");

                Files.writeString(entry.getValue(), replaceFrontMatter(htmlContent, htmlFrontMatter, merged));
                Files.delete(mdFile);
            }
        }
    }

    /**
     * Rename content files without frontmatter that are AsciiDoc include targets.
     * Adds a {@code _} prefix so Roq ignores them, and updates include directives in sibling files.
     */
    public void prefixIncludeTargets(Path contentDir) throws IOException {
        if (!Files.isDirectory(contentDir)) {
            return;
        }

        Path[] allFiles = findContentFiles(contentDir);
        List<Path> noFrontmatter = new ArrayList<>();

        for (Path file : allFiles) {
            String name = file.getFileName().toString();
            if (name.startsWith("_")) {
                continue;
            }
            String firstLine = Files.readString(file).lines().findFirst().orElse("");
            if (!"---".equals(firstLine.trim())) {
                noFrontmatter.add(file);
            }
        }

        for (Path file : noFrontmatter) {
            String basename = file.getFileName().toString();
            Path dir = file.getParent();
            boolean included = false;

            for (Path sibling : allFiles) {
                if (sibling.equals(file) || !sibling.getParent().equals(dir) || !Files.exists(sibling)) {
                    continue;
                }
                String content = Files.readString(sibling);
                if (content.contains("include::" + basename + "[")) {
                    included = true;
                    break;
                }
            }

            if (included) {
                String prefixed = "_" + basename;
                Files.move(file, dir.resolve(prefixed));
                for (Path sibling : allFiles) {
                    if (sibling.equals(file) || !sibling.getParent().equals(dir) || !Files.exists(sibling)) {
                        continue;
                    }
                    String content = Files.readString(sibling);
                    if (content.contains("include::" + basename + "[")) {
                        content = content.replace("include::" + basename + "[", "include::" + prefixed + "[");
                        Files.writeString(sibling, content);
                    }
                }
                System.out.println("  [PREFIX] " + basename + " → " + prefixed);
            }
        }
    }

    private String getPaginationConfig(JsonNode config, String key, String defaultValue) {
        if (config == null || !config.has("pagination")) {
            return defaultValue;
        }
        JsonNode pagination = config.get("pagination");
        if (!pagination.has(key)) {
            return defaultValue;
        }
        return pagination.get(key).asText();
    }

    private Path[] findContentFiles(Path contentDir) throws IOException {
        try (Stream<Path> paths = Files.walk(contentDir)) {
            return paths
                    .filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.endsWith(".md") || name.endsWith(".adoc") || name.endsWith(".asciidoc");
                    })
                    .toArray(Path[]::new);
        }
    }

    /**
     * The key patterns only ever apply to the front matter, never to the page body.
     */
    private static String replaceFrontMatter(String content, String frontMatter, String converted) {
        return converted + content.substring(frontMatter.length());
    }

    private static String stripExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }
}
