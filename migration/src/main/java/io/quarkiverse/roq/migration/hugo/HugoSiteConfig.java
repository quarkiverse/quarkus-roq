package io.quarkiverse.roq.migration.hugo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;

import io.quarkiverse.roq.migration.SiteFiles;
import io.quarkiverse.roq.migration.engine.TargetSite;

/**
 * Writes the {@code config/application.properties} of the Roq site.
 * <p>
 * A Hugo site may keep its configuration in {@code config/_default/} and one directory for each environment, which is
 * not what Roq reads from {@code config/}, so it goes first.
 */
final class HugoSiteConfig {

    private HugoSiteConfig() {
    }

    static void write(HugoConfig config, TargetSite site) throws IOException {
        Path dir = site.dir().resolve("config");
        if (Files.isDirectory(dir.resolve("_default"))) {
            String files = SiteFiles.files(dir, p -> true).stream()
                    .map(p -> "config/" + SiteFiles.relativePath(dir, p)).sorted().collect(Collectors.joining(", "));
            SiteFiles.deleteTree(dir);
            site.report().todo("The Hugo configuration was removed and replaced with config/application.properties: move "
                    + "its parameters, menus and other settings to Roq's configuration or data files. It had: " + files);
        }
        Path file = dir.resolve("application.properties");
        StringBuilder properties = new StringBuilder(Files.exists(file) ? Files.readString(file) : "");
        if (!properties.isEmpty() && properties.charAt(properties.length() - 1) != '\n') {
            properties.append("\n");
        }
        if (config.publishedUrl() != null) {
            properties.append("site.url=").append(config.publishedUrl()).append("\n");
        }
        properties.append("quarkus.qute.alt-expr-syntax=true\n");
        Files.createDirectories(dir);
        Files.writeString(file, properties.toString());
    }
}
