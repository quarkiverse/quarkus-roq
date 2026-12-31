package io.quarkiverse.roq.migration.hugo;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.toml.TomlMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLGenerator;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

import io.quarkiverse.roq.migration.FrontMatter;
import io.quarkiverse.roq.migration.SiteFiles;
import io.quarkiverse.roq.migration.engine.TargetSite;

/**
 * Converts the front matter of Hugo pages to the YAML front matter Roq reads.
 * <p>
 * Hugo accepts TOML between {@code +++}, JSON, and YAML between {@code ---}; Roq reads only the last. Roq also reads
 * dates in its own format, and a {@code layout} must name a Roq layout, which a Hugo template is not. A page that needs
 * no change is left byte for byte as it is.
 */
final class HugoFrontMatter {

    private static final Pattern PAGE = Pattern.compile(".*\\.(md|markdown|html|adoc)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TOML = Pattern.compile("\\A\\+\\+\\+[ \\t]*\\R(.*?)^\\+\\+\\+[ \\t]*(?:\\R|\\z)",
            Pattern.DOTALL | Pattern.MULTILINE);
    private static final String IMAGES_DIRECTORY = "images/";
    private static final Pattern JSON_START = Pattern.compile("\\A\\{\\s*[\"}]");
    private static final DateTimeFormatter ROQ_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss Z");
    private static final DateTimeFormatter ROQ_LOCAL_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final YAMLMapper YAML = YAMLMapper.builder().disable(YAMLGenerator.Feature.WRITE_DOC_START_MARKER)
            .build();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TomlMapper TOML_MAPPER = new TomlMapper();

    private HugoFrontMatter() {
    }

    /**
     * A page's front matter and the text after it.
     */
    private record Page(ObjectNode data, String body, boolean yaml) {
    }

    static void convert(TargetSite site) throws IOException {
        Path content = site.dir().resolve("content");
        Predicate<String> siteFile = path -> isFile(site.dir().resolve("public"), path)
                || isFile(site.dir().resolve("assets"), path);
        int converted = 0;
        int withoutLayout = 0;
        int renamedLinks = 0;
        for (Path file : SiteFiles.files(content, p -> PAGE.matcher(p.getFileName().toString()).matches())) {
            String name = "content/" + SiteFiles.relativePath(content, file);
            if (Files.isSymbolicLink(file)) {
                site.report().todo(name + " is a symbolic link, so it was left as it is: converting it would change the file "
                        + "it points to");
                continue;
            }
            String text;
            try {
                text = HugoConfig.withoutByteOrderMark(Files.readString(file));
            } catch (CharacterCodingException e) {
                site.report().todo("Could not read " + name + " as UTF-8, so it was left as it is");
                continue;
            }
            Page page;
            try {
                page = read(text);
            } catch (JsonProcessingException e) {
                site.report().todo("Could not read the front matter of " + name + ", so it was left as it is: "
                        + e.getOriginalMessage().lines().findFirst().orElse(""));
                continue;
            }
            if (page == null) {
                continue;
            }
            ObjectNode original = page.data().deepCopy();
            Set<String> clashes = new TreeSet<>();
            ObjectNode keys = lowerCaseKeys(page.data(), clashes);
            if (!clashes.isEmpty()) {
                site.report().todo(name + " has the key " + String.join(", ", clashes) + " more than once, whatever the "
                        + "case: Hugo reads them as one and the last value was kept");
            }
            boolean hadLayout = keys.has("layout");
            boolean hadLink = keys.has("link");
            ObjectNode data = adapt(keys, siteFile);
            if (page.yaml() && data.equals(original)) {
                continue;
            }
            Files.writeString(file, render(data, page.body()));
            if (!page.yaml()) {
                converted++;
            }
            if (hadLayout) {
                withoutLayout++;
            }
            if (hadLink) {
                renamedLinks++;
            }
        }
        if (converted > 0) {
            site.report().info("Converted the front matter of " + converted + " pages to YAML");
        }
        if (renamedLinks > 0) {
            site.report().todo("Renamed the link of " + renamedLinks + " pages to hugo-link: Roq reads link as the URL "
                    + "of the page, where Hugo uses it as any other parameter. Read hugo-link where the templates use it");
        }
        if (withoutLayout > 0) {
            site.report().todo("Removed the layout from " + withoutLayout + " pages: it names a Hugo template, which Roq "
                    + "cannot use. Give them a Roq layout once the templates are converted");
        }
    }

    /**
     * @return the page as Roq reads it: the data as YAML front matter, then the body
     */
    static String render(ObjectNode data, String body) throws JsonProcessingException {
        return "---\n" + (data.isEmpty() ? "" : YAML.writeValueAsString(data)) + "---\n" + body;
    }

    /**
     * @return the page's front matter, or null if it has none
     */
    private static Page read(String text) throws IOException {
        Matcher toml = TOML.matcher(text);
        if (toml.find()) {
            return new Page(object(TOML_MAPPER.readTree(toml.group(1))), text.substring(toml.end()), false);
        }
        if (JSON_START.matcher(text).find()) {
            try (JsonParser parser = JSON.createParser(text)) {
                ObjectNode data = object(JSON.readTree(parser));
                String rest = text.substring((int) parser.currentLocation().getCharOffset());
                return new Page(data, rest.replaceFirst("^[ \\t]*\\R", ""), false);
            }
        }
        if (FrontMatter.isPresent(text)) {
            return new Page(yaml(FrontMatter.block(text)), FrontMatter.strip(text), true);
        }
        return null;
    }

    /**
     * Reads the block Roq takes as the front matter, where {@link FrontMatter#read} stops at the first {@code ---} in
     * the text, even inside a value.
     */
    private static ObjectNode yaml(String block) throws JsonProcessingException {
        String yaml = block.substring(block.indexOf('\n') + 1, block.lastIndexOf("---"));
        return yaml.isBlank() ? JSON.createObjectNode() : object(YAML.readTree(yaml));
    }

    private static ObjectNode object(JsonNode node) {
        return node instanceof ObjectNode object ? object : JSON.createObjectNode();
    }

    /**
     * Hugo reads the keys of the front matter whatever their case, and gives them to the templates in lower case.
     */
    private static ObjectNode lowerCaseKeys(ObjectNode data, Set<String> clashes) {
        ObjectNode lower = JSON.createObjectNode();
        for (Map.Entry<String, JsonNode> field : data.properties()) {
            String key = field.getKey().toLowerCase(Locale.ROOT);
            if (lower.has(key)) {
                clashes.add(key);
            }
            lower.set(key, field.getValue());
        }
        return lower;
    }

    /**
     * Renames the {@code url} to the {@code link} Roq calls it, and a Hugo {@code link} parameter out of its way, writes
     * the date as Roq reads it, drops the layout, and writes the {@code image} as Roq looks it up when the site has the
     * file.
     */
    private static ObjectNode adapt(ObjectNode data, Predicate<String> siteFile) {
        ObjectNode adapted = JSON.createObjectNode();
        for (Map.Entry<String, JsonNode> field : data.properties()) {
            String key = field.getKey();
            JsonNode value = field.getValue();
            if (key.equals("layout")) {
                continue;
            }
            if (key.equals("link")) {
                key = "hugo-link";
            } else if (key.equals("url")) {
                key = "link";
            }
            if (key.equals("date") && value.isTextual()) {
                value = JSON.getNodeFactory().textNode(roqDate(value.asText()));
            }
            if (key.equals("image") && value.isTextual() && siteFile.test(value.asText())) {
                value = JSON.getNodeFactory().textNode(roqImage(value.asText()));
            }
            adapted.set(key, value);
        }
        return adapted;
    }

    /**
     * Roq finds a name in its images directory, {@code images/} unless set, and takes one that starts with a slash from
     * the site root, where Hugo takes every image from the site root.
     */
    private static String roqImage(String path) {
        return path.startsWith(IMAGES_DIRECTORY) ? path.substring(IMAGES_DIRECTORY.length()) : "/" + path;
    }

    private static boolean isFile(Path base, String path) {
        try {
            return !path.startsWith("/") && Files.isRegularFile(base.resolve(path).normalize())
                    && base.resolve(path).normalize().startsWith(base);
        } catch (InvalidPathException e) {
            return false;
        }
    }

    /**
     * Roq reads {@code yyyy-MM-dd[ HH:mm][:ss][ Z]}, where Hugo writes ISO dates with a {@code T} and an offset like
     * {@code +02:00}.
     *
     * @return the date as Roq reads it; the text itself if it is not an ISO date and time
     */
    static String roqDate(String value) {
        try {
            return ROQ_DATE.format(OffsetDateTime.parse(value));
        } catch (DateTimeParseException e) {
            try {
                return ROQ_LOCAL_DATE.format(LocalDateTime.parse(value));
            } catch (DateTimeParseException ignored) {
                return value;
            }
        }
    }
}
