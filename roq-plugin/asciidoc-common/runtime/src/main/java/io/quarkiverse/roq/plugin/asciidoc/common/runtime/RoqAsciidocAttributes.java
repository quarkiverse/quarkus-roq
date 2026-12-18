package io.quarkiverse.roq.plugin.asciidoc.common.runtime;

import java.nio.file.Path;

import io.quarkiverse.tools.stringpaths.StringPaths;

/**
 * How the Roq AsciiDoc plugins read the values of {@code quarkus.asciidoc.attributes.*}, and the {@code site-root}
 * attribute that the AsciidoctorJ plugin and the conversion to Markdown set for a page.
 */
public final class RoqAsciidocAttributes {
    /**
     * Value of a boolean attribute (a flag that is set or unset, such as {@code sectanchors}), since SmallRye Config
     * rejects empty map values.
     */
    public static final String TRUE = Boolean.TRUE.toString();

    /**
     * Marker for a value attribute that must be empty (such as {@code idprefix}), since SmallRye Config rejects empty
     * map values. The Jekyll migration tool writes the same marker from its own copy of this constant.
     */
    // TODO write the marker in the javadoc of AsciidoctorJConfig and AsciidocCommonConfig once
    // https://github.com/quarkusio/quarkus/pull/57909 is released (until then the generated config docs would render
    // <<empty>> as a broken xref)
    public static final String EMPTY = "<<empty>>";

    /**
     * Name of the attribute that holds the site directory, so that a page can include a file from anywhere in the site
     * whatever its own depth: {@code include::{site-root}/public/examples/script.sh[]}.
     */
    public static final String SITE_ROOT = "site-root";

    private RoqAsciidocAttributes() {
    }

    /**
     * The value that the AsciiDoc parser gets for a configured value: {@link #TRUE} and {@link #EMPTY} become an empty
     * value, any other value is kept.
     */
    public static String value(String configured) {
        return TRUE.equals(configured) || EMPTY.equals(configured) ? "" : configured;
    }

    /**
     * The value of {@link #SITE_ROOT}: the absolute path of the site directory, or null when the site directory is
     * unknown. It is written with forward slashes on every platform, because AsciiDoc can read a backslash in text as
     * an escape.
     */
    public static String siteRoot(String siteDir) {
        if (siteDir == null || siteDir.isBlank()) {
            return null;
        }
        return StringPaths.toUnixPath(Path.of(siteDir).toAbsolutePath().normalize().toString());
    }
}
