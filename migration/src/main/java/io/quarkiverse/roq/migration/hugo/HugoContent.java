package io.quarkiverse.roq.migration.hugo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.quarkiverse.roq.migration.SiteFiles;
import io.quarkiverse.roq.migration.engine.TargetSite;

/**
 * Moves a Hugo site's pages and static files into the Roq layout.
 * <p>
 * Page bundles need no move: a bundle's page and the files next to it are in {@code content/} in Roq too.
 */
final class HugoContent {

    private static final Pattern PAGE_EXTENSION = Pattern.compile("md|markdown|mdown|html|htm|adoc|asciidoc|org|rst|pandoc",
            Pattern.CASE_INSENSITIVE);

    private HugoContent() {
    }

    /**
     * Hugo builds the site in {@code public/}, where Roq has the site's static files, so the build output goes first.
     * The same goes for {@code resources/}, Hugo's cache of generated images and stylesheets.
     */
    static void move(HugoConfig config, TargetSite site) throws IOException {
        Path dir = site.dir();
        SiteFiles.deleteTree(dir.resolve("public"));
        SiteFiles.deleteTree(dir.resolve("resources"));
        Files.deleteIfExists(dir.resolve(".hugo_build.lock"));
        moveStaticFiles(site);
        useContentDirectory(config, site);
        keepDefaultLanguage(config, site);
        renameSectionPages(site);
        writeHomePage(config, site);
        SiteFiles.ignoreRoqOutput(dir, site.report());
    }

    /**
     * A {@code static} that is a symbolic link points outside the site, so its files are copied and the link is removed
     * rather than moving the files of another directory.
     */
    private static void moveStaticFiles(TargetSite site) throws IOException {
        Path statics = site.dir().resolve("static");
        Path pub = site.dir().resolve("public");
        if (!Files.isSymbolicLink(statics)) {
            SiteFiles.moveTree(statics, pub);
            return;
        }
        SiteFiles.copyTree(statics.toRealPath(), pub);
        Files.delete(statics);
        site.report().todo("static/ was a symbolic link, so its files were copied into public/; the copy no longer follows "
                + "the original directory");
    }

    /**
     * Hugo takes its pages from the {@code contentDir} of its configuration, often {@code content/en} for a site with
     * one language, and builds their URLs from there. Roq takes them from {@code content/}, so the directory becomes it
     * and what else was in {@code content/} is removed.
     */
    private static void useContentDirectory(HugoConfig config, TargetSite site) throws IOException {
        Path dir = site.dir();
        Path content = dir.resolve("content");
        Path configured = dir.resolve(config.contentDir()).normalize();
        if (configured.equals(content)) {
            return;
        }
        if (configured.equals(dir) || !configured.startsWith(dir) || !Files.isDirectory(configured)) {
            site.report().todo("The contentDir '" + config.contentDir() + "' of the configuration is not a directory inside "
                    + "the site, so content/ was used");
            return;
        }
        Path staged = dir.resolve("content.hugo");
        SiteFiles.moveTree(configured, staged);
        Map<String, Integer> leftOut = new TreeMap<>();
        for (Path file : SiteFiles.files(content, p -> true)) {
            leftOut.merge("content/" + content.relativize(file).getName(0), 1, Integer::sum);
        }
        SiteFiles.deleteTree(content);
        SiteFiles.moveTree(staged, content);
        site.report().info("Took the pages from " + config.contentDir() + ", the contentDir of the configuration");
        if (!leftOut.isEmpty()) {
            site.report().todo("Hugo takes its pages from " + config.contentDir() + ", so what else was in content/ was "
                    + "removed: " + leftOut.entrySet().stream()
                            .map(e -> e.getKey() + " (" + e.getValue() + (e.getValue() == 1 ? " file)" : " files)"))
                            .collect(Collectors.joining(", ")));
        }
    }

    /**
     * Hugo's {@code _index.md} is the page of a section, and of the site for the one at the top. Roq ignores the files
     * that start with an underscore, and shows an {@code index.md} at the URL of its folder.
     */
    private static void renameSectionPages(TargetSite site) throws IOException {
        int renamed = 0;
        Path content = site.dir().resolve("content");
        for (Path file : SiteFiles.files(content, p -> p.getFileName().toString().startsWith("_index."))) {
            Path index = file.resolveSibling(file.getFileName().toString().substring(1));
            if (Files.exists(index)) {
                site.report().todo("content/" + SiteFiles.relativePath(content, file) + " was not renamed because "
                        + index.getFileName() + " exists, so Roq ignores it: merge the two by hand");
            } else {
                Files.move(file, index);
                renamed++;
            }
        }
        if (renamed > 0) {
            site.report().info("Renamed the _index pages of " + renamed + " sections to index");
        }
    }

    /**
     * Roq has no site without a home page, and a Hugo site often has none in {@code content/}, as its theme builds it.
     */
    private static void writeHomePage(HugoConfig config, TargetSite site) throws IOException {
        Path content = site.dir().resolve("content");
        if (!SiteFiles.files(content, p -> p.getParent().equals(content) && p.getFileName().toString().startsWith("index."))
                .isEmpty()) {
            return;
        }
        ObjectNode data = JsonNodeFactory.instance.objectNode().put("title", config.title() != null ? config.title() : "Home");
        Files.createDirectories(content);
        Files.writeString(content.resolve("index.md"), HugoFrontMatter.render(data, ""));
        site.report().todo("Write the home page in content/index.md, which has only the title of the site: Hugo built it "
                + "from a template of the theme");
    }

    /**
     * Hugo puts a page's language before its extension, as in {@code index.pt.md}. Roq has no multiple languages yet,
     * so the pages in the default language lose the suffix and the others are left out. The other files, such as an
     * image next to a page, keep their names, as Hugo publishes them and the pages refer to them with the suffix.
     */
    private static void keepDefaultLanguage(HugoConfig config, TargetSite site) throws IOException {
        Map<String, Integer> leftOut = new TreeMap<>();
        for (Path file : SiteFiles.files(site.dir().resolve("content"), p -> true)) {
            String name = file.getFileName().toString();
            int extension = name.lastIndexOf('.');
            int suffix = extension > 0 ? name.lastIndexOf('.', extension - 1) : -1;
            if (suffix <= 0) {
                continue;
            }
            String language = name.substring(suffix + 1, extension);
            if (!config.languages().contains(language)) {
                continue;
            }
            if (language.equals(config.defaultLanguage())) {
                keepInDefaultLanguage(file, name, suffix, extension, site);
            } else {
                Files.delete(file);
                leftOut.merge(language, 1, Integer::sum);
            }
        }
        if (!leftOut.isEmpty()) {
            String languages = leftOut.entrySet().stream()
                    .map(e -> e.getKey() + " (" + e.getValue() + (e.getValue() == 1 ? " file)" : " files)"))
                    .collect(Collectors.joining(", "));
            site.report().todo("Roq does not support multiple languages yet, so only the pages in the default language ("
                    + config.defaultLanguage() + ") were migrated; left out: " + languages);
        }
    }

    private static void keepInDefaultLanguage(Path file, String name, int suffix, int extension, TargetSite site)
            throws IOException {
        if (!PAGE_EXTENSION.matcher(name.substring(extension + 1)).matches()) {
            return;
        }
        Path content = site.dir().resolve("content");
        Path target = file.resolveSibling(name.substring(0, suffix) + name.substring(extension));
        if (Files.exists(target)) {
            site.report().todo("Kept both content/" + SiteFiles.relativePath(content, file) + " and content/"
                    + SiteFiles.relativePath(content, target) + ": the default language has the page without a suffix "
                    + "too. Remove the one you do not want");
            return;
        }
        Files.move(file, target);
    }
}
