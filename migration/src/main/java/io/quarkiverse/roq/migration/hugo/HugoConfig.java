package io.quarkiverse.roq.migration.hugo;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.toml.TomlMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

import io.quarkiverse.roq.migration.engine.MigrationException;
import io.quarkiverse.roq.migration.engine.SourceSite;

/**
 * The settings of a Hugo site's configuration that the migration uses.
 * <p>
 * Hugo reads its configuration from TOML, YAML or JSON, and matches keys case-insensitively. It is in one file at the
 * site root, or in {@code config/_default/}, where the languages may have a file of their own. Other configuration
 * directories, for the environments, are not read.
 *
 * @param file the configuration file, relative to the site root
 * @param baseUrl where the site is published; null if not set
 * @param title the site title; null if not set
 * @param defaultLanguage the language of the pages without a language suffix; {@code en} unless set
 * @param languages the languages the site configures, empty for a site with one language and no suffixes
 * @param contentDir where the pages are, relative to the site root; {@code content} unless set
 */
record HugoConfig(String file, String baseUrl, String title, String defaultLanguage, List<String> languages,
        String contentDir) {

    /**
     * @return where the site is published, if the {@code baseURL} is an absolute URL; null if it is not
     */
    String publishedUrl() {
        if (baseUrl == null || !baseUrl.matches("https?://\\S+")) {
            return null;
        }
        try {
            URI.create(baseUrl);
            return baseUrl;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static final List<String> EXTENSIONS = List.of("toml", "yaml", "yml", "json");
    private static final String CONFIG_DIRECTORY = "config/_default/";

    static final List<String> FILES = Stream.of("hugo", "config")
            .flatMap(name -> EXTENSIONS.stream().map(extension -> name + "." + extension)).toList();

    /**
     * @return the configuration file, relative to the site root; null if there is none
     */
    static String find(SourceSite source) {
        return Stream.concat(FILES.stream(), FILES.stream().map(file -> CONFIG_DIRECTORY + file))
                .filter(source::isFile).findFirst().orElse(null);
    }

    static HugoConfig read(SourceSite source) throws MigrationException {
        String file = find(source);
        if (file == null) {
            throw new MigrationException("No Hugo configuration file (" + String.join(", ", FILES) + ") found in "
                    + source.name());
        }
        JsonNode root = parse(source, file);
        List<String> languages = languages(field(root, "languages"));
        if (languages.isEmpty() && file.startsWith(CONFIG_DIRECTORY)) {
            String languagesFile = EXTENSIONS.stream().map(extension -> CONFIG_DIRECTORY + "languages." + extension)
                    .filter(source::isFile).findFirst().orElse(null);
            languages = languagesFile == null ? List.of() : languages(parse(source, languagesFile));
        }
        String defaultLanguage = text(root, "defaultContentLanguage");
        String contentDir = text(root, "contentDir");
        return new HugoConfig(file, text(root, "baseURL"), text(root, "title"),
                defaultLanguage != null ? defaultLanguage : "en", languages,
                contentDir != null && !contentDir.isBlank() ? contentDir : "content");
    }

    private static JsonNode parse(SourceSite source, String file) throws MigrationException {
        try {
            return mapper(file).readTree(withoutByteOrderMark(source.readString(file)));
        } catch (JsonProcessingException e) {
            throw new MigrationException("Cannot parse " + file + ": " + e.getOriginalMessage(), e);
        }
    }

    static String withoutByteOrderMark(String text) {
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    private static ObjectMapper mapper(String file) {
        if (file.endsWith(".toml")) {
            return new TomlMapper();
        }
        return file.endsWith(".json") ? new ObjectMapper() : new YAMLMapper();
    }

    private static JsonNode field(JsonNode root, String key) {
        for (Map.Entry<String, JsonNode> field : root.properties()) {
            if (field.getKey().equalsIgnoreCase(key)) {
                return field.getValue();
            }
        }
        return null;
    }

    private static String text(JsonNode root, String key) {
        JsonNode value = field(root, key);
        return value != null && value.isValueNode() ? value.asText() : null;
    }

    private static List<String> languages(JsonNode languages) {
        if (languages == null || !languages.isObject()) {
            return List.of();
        }
        return languages.properties().stream().map(Map.Entry::getKey).toList();
    }
}
