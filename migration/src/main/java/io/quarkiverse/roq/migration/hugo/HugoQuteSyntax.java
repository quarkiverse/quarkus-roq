package io.quarkiverse.roq.migration.hugo;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.quarkiverse.roq.migration.FrontMatter;
import io.quarkiverse.roq.migration.SiteFiles;
import io.quarkiverse.roq.migration.engine.TargetSite;

/**
 * Keeps the Markdown of a Hugo site from breaking the build of the Roq site.
 * <p>
 * Roq reads a page as a Qute template before it reads the Markdown, so {@code {#id}} after a heading, which Hugo
 * takes as the id of the heading, is a Qute section that fails the build. The heading attribute becomes an anchor, and
 * what else Qute would take for its syntax is escaped. With {@code quarkus.qute.alt-expr-syntax=true} an expression
 * starts with <code>&#123;=</code>, so the braces of shortcodes and of {@code {name}} are left as they are. The braces
 * that start Qute syntax are escaped everywhere, code included, where Qute reads them too.
 */
final class HugoQuteSyntax {

    private static final Pattern MARKDOWN = Pattern.compile(".*\\.(md|markdown)", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEADING = Pattern.compile("^(#{1,6})[ \\t]++(.*?)[ \\t]*+\\{([^{}]*)}[ \\t]*+$");
    private static final Pattern ID = Pattern.compile("(?:^|\\s)#([\\p{L}\\p{N}_:.-]+)");
    private static final Pattern FENCE = Pattern.compile("^ {0,3}(```|~~~)");
    private static final Pattern QUTE_SYNTAX = Pattern.compile("(?<!\\\\)((?:\\\\\\\\)*)\\{(?=[#/!@=|])");

    private HugoQuteSyntax() {
    }

    static void convert(TargetSite site) throws IOException {
        Path content = site.dir().resolve("content");
        int converted = 0;
        for (Path file : SiteFiles.files(content, p -> MARKDOWN.matcher(p.getFileName().toString()).matches())) {
            if (Files.isSymbolicLink(file)) {
                continue;
            }
            String text;
            try {
                text = Files.readString(file);
            } catch (CharacterCodingException e) {
                continue;
            }
            String frontMatter = FrontMatter.block(text);
            String body = text.substring(frontMatter.length());
            String safe = convertBody(body);
            if (!safe.equals(body)) {
                Files.writeString(file, frontMatter + safe);
                converted++;
            }
        }
        if (converted > 0) {
            site.report().info("Made the Markdown of " + converted + " pages safe for Qute: heading ids and braces");
        }
    }

    static String convertBody(String body) {
        StringBuilder out = new StringBuilder();
        boolean inFence = false;
        boolean previousBlank = true;
        for (String line : body.split("(?<=\n)")) {
            String text = line.stripTrailing();
            if (FENCE.matcher(text).find()) {
                inFence = !inFence;
            }
            Matcher heading = inFence ? null : HEADING.matcher(text);
            if (heading != null && heading.matches()) {
                String title = heading.group(2);
                Matcher id = ID.matcher(heading.group(3));
                if (id.find() && !id.group(1).equals(autoId(title))) {
                    out.append(previousBlank ? "" : "\n").append("<a id=\"").append(id.group(1)).append("\"></a>\n\n");
                }
                out.append(heading.group(1)).append(" ").append(title).append(line.substring(text.length()));
            } else {
                out.append(line);
            }
            previousBlank = text.isBlank();
        }
        return QUTE_SYNTAX.matcher(out).replaceAll("$1\\\\{");
    }

    /**
     * @return the id Roq gives a heading: its text in lower case, without punctuation, and with a hyphen for each space
     */
    private static String autoId(String title) {
        return title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}\\s_-]", "").trim().replaceAll("\\s+", "-");
    }
}
