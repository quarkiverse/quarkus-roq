package io.quarkiverse.roq.plugin.asciidoctorj.runtime;

import static io.quarkiverse.roq.frontmatter.runtime.model.RoqUrl.parentPath;
import static org.asciidoctor.Options.BASEDIR;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.asciidoctor.Asciidoctor;
import org.asciidoctor.Attributes;
import org.asciidoctor.AttributesBuilder;
import org.asciidoctor.Options;
import org.asciidoctor.OptionsBuilder;
import org.asciidoctor.SafeMode;
import org.asciidoctor.ast.Document;
import org.jboss.logging.Logger;

import io.quarkiverse.roq.frontmatter.runtime.RoqTemplateAttributes;
import io.quarkiverse.roq.plugin.asciidoc.common.runtime.RoqAsciidocAttributes;
import io.quarkiverse.tools.stringpaths.StringPaths;

@Singleton
public class AsciidoctorJConverter {

    private static final Logger LOG = Logger.getLogger(AsciidoctorJConverter.class);
    public static final String ROOTDIR = "root_dir";
    public static final String PAGEDIR = "page_dir";
    public static final String TRUE = Boolean.TRUE.toString();
    // Kept for compatibility, see RoqAsciidocAttributes.EMPTY.
    public static final String EMPTY = RoqAsciidocAttributes.EMPTY;

    private final Asciidoctor asciidoctor;
    private final Map<String, String> configuredAttributes;
    private final SafeMode safeMode;
    private final AsciidoctorJConfig.BaseDir baseDir;

    @Inject
    public AsciidoctorJConverter(AsciidoctorJConfig config) {
        this(config.attributes(), config.safeMode(), config.baseDir());
    }

    public AsciidoctorJConverter(Map<String, String> configuredAttributes) {
        this(configuredAttributes, SafeMode.SAFE, AsciidoctorJConfig.BaseDir.PAGE);
    }

    public AsciidoctorJConverter(Map<String, String> configuredAttributes, AsciidoctorJConfig.BaseDir baseDir) {
        this(configuredAttributes, SafeMode.SAFE, baseDir);
    }

    public AsciidoctorJConverter(Map<String, String> configuredAttributes, SafeMode safeMode,
            AsciidoctorJConfig.BaseDir baseDir) {
        this.configuredAttributes = configuredAttributes;
        this.safeMode = safeMode;
        this.baseDir = baseDir;
        LOG.info("Starting Asciidoctorj...");
        final Instant start = Instant.now();
        this.asciidoctor = Asciidoctor.Factory.create();
        asciidoctor.requireLibrary("asciidoctor-diagram");
        asciidoctor.javaExtensionRegistry().includeProcessor(new AsciidocJInclude());
        LOG.infof("Asciidoctorj started in %sms with safe mode: %s", Duration.between(start, Instant.now()).toMillis(),
                safeMode);

    }

    public Options createOptions(Map<String, String> asciidocAttributes, RoqTemplateAttributes templateAttributes) {

        // Set relfileprefix and relfilesuffix based on the page's collection path
        // This ensures xrefs generate absolute paths like /guides/file/ instead of ../file/
        // The relative path fails if pages are accessed without a trailing slash
        String relfileprefix = "../"; // fallback to relative
        if (templateAttributes.pageUrl() != null) {
            String basePath = parentPath(templateAttributes.pageUrl());
            if (basePath != null) {
                relfileprefix = basePath;
            }
        }

        final AttributesBuilder attributes = Attributes.builder()
                .attribute("showtitle@", "")
                .attribute("sitegen@", "roq")
                .attribute("relfileprefix@", relfileprefix)
                .attribute("relfilesuffix@", "/")
                .attribute("noheader@", "");
        if (templateAttributes.pageUrl() != null) {
            attributes.attribute("page-url", templateAttributes.pageUrl());
        }
        if (templateAttributes.pagePath() != null) {
            attributes.attribute("page-path", templateAttributes.pagePath());
        }
        if (templateAttributes.siteUrl() != null) {
            attributes.attribute("site-url", templateAttributes.siteUrl());
        }
        if (templateAttributes.sitePath() != null) {
            attributes.attribute("site-path", templateAttributes.sitePath());
        }
        final String siteRoot = RoqAsciidocAttributes.siteRoot(templateAttributes.sourceRootPath());
        if (siteRoot != null) {
            attributes.attribute(RoqAsciidocAttributes.SITE_ROOT, siteRoot);
        }
        // SmallRye Config cannot represent empty-string map values, so boolean
        // AsciiDoc attributes (e.g. sectanchors) are stored as "true" in config.
        // Convert back to "" so AsciidoctorJ sees them as boolean flags.
        // Value attributes that must be empty (e.g. idprefix) use the EMPTY marker instead.
        configuredAttributes.forEach((k, v) -> attributes.attribute(k, RoqAsciidocAttributes.value(v)));
        asciidocAttributes.forEach(attributes::attribute);

        final OptionsBuilder optionsBuilder = Options.builder();
        if (templateAttributes.sourcePath() != null) {
            Path sourcePath = Paths.get(templateAttributes.sourcePath());
            Path pageDir = sourcePath.getParent().toAbsolutePath();
            String rootDir = templateAttributes.sourceRootPath();
            optionsBuilder.option(PAGEDIR, pageDir.toString());
            optionsBuilder.option(ROOTDIR, rootDir);
            // base_dir doubles as the safe-mode jail: file operations on the Ruby side must live below it.
            // Rooting it at the site directory allows reading from and writing to any location under the site.
            optionsBuilder.option(BASEDIR, resolveBaseDir(pageDir, rootDir).toString());
            attributes.attribute("docname", StringPaths.removeExtension(sourcePath.getFileName().toString()));
        }
        return optionsBuilder
                .safe(safeMode)
                .backend("html5")
                .attributes(attributes.build())
                .build();
    }

    private Path resolveBaseDir(Path pageDir, String rootDir) {
        if (baseDir == AsciidoctorJConfig.BaseDir.SITE && rootDir != null && !rootDir.isBlank()) {
            return Paths.get(rootDir).toAbsolutePath();
        }
        return pageDir;
    }

    public String apply(String asciidoc,
            Map<String, String> asciidocAttributes,
            RoqTemplateAttributes templateAttributes) {
        Options options = createOptions(asciidocAttributes, templateAttributes);
        // Cleaning the content from global indentation is necessary because
        // AsciiDoc content is not supposed to be indented globally
        // In Qute context it might often be indented
        final Document doc = asciidoctor.load(trimIndent(asciidoc), options);
        return doc.convert();
    }

    public static String trimIndent(String content) {
        int minIndent = Integer.MAX_VALUE;
        boolean foundNonEmptyLine = false;

        // Calculate minimum indentation in a single pass
        final String[] lines = content.split("\\v");
        for (String line : lines) {
            if (!line.trim().isEmpty()) {
                int leadingSpaces = line.indexOf(line.trim());
                minIndent = Math.min(minIndent, leadingSpaces);
                foundNonEmptyLine = true;
            }
        }

        // If no indentation needs removal, or all lines are empty, return original content
        if (!foundNonEmptyLine || minIndent == 0) {
            return content;
        }

        // Build the output with trimmed indent
        StringBuilder result = new StringBuilder();
        for (String line : lines) {
            if (line.length() >= minIndent) {
                result.append(line.substring(minIndent));
            } else {
                result.append(line); // Preserve empty lines as-is
            }
            result.append("\n");
        }

        return result.toString();
    }

}
