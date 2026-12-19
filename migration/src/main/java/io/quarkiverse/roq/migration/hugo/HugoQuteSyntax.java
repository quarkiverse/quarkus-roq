package io.quarkiverse.roq.migration.hugo;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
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

    private static final int LISTED = 10;

    private HugoQuteSyntax() {
    }

    static void convert(TargetSite site) throws IOException {
        Path content = site.dir().resolve("content");
        HugoShortcodes.PageIndex pages = HugoShortcodes.PageIndex.of(content);
        int converted = 0;
        Map<String, Set<String>> unsupported = new TreeMap<>();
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
            String name = "content/" + SiteFiles.relativePath(content, file);
            HugoShortcodes shortcodes = new HugoShortcodes(SiteFiles.relativePath(content, file), pages);
            String frontMatter = FrontMatter.block(text);
            String body = text.substring(frontMatter.length());
            String safe = convertBody(body, shortcodes);
            if (!safe.equals(body)) {
                Files.writeString(file, frontMatter + safe);
                converted++;
            }
            shortcodes.unsupported()
                    .forEach(shortcode -> unsupported.computeIfAbsent(shortcode, k -> new TreeSet<>()).add(name));
            for (String note : shortcodes.notes()) {
                site.report().todo(name + ": " + note + ", so the shortcode was left as it is");
            }
        }
        if (converted > 0) {
            site.report().info("Converted the heading ids, braces and built-in shortcodes of the Markdown of " + converted
                    + " pages for Qute");
        }
        unsupported.forEach((shortcode, pagesUsing) -> site.report().todo("Convert the shortcode " + shortcode
                + ", which Hugo does not ship with and was left as it is, in " + names(pagesUsing)));
    }

    private static String names(Set<String> pages) {
        List<String> names = new ArrayList<>(pages);
        return names.size() <= LISTED ? String.join(", ", names)
                : String.join(", ", names.subList(0, LISTED)) + " and " + (names.size() - LISTED) + " more";
    }

    static String convertBody(String body) {
        return convertBody(body, HugoShortcodes.standalone());
    }

    static String convertBody(String body, HugoShortcodes shortcodes) {
        StringBuilder out = new StringBuilder();
        boolean inFence = false;
        boolean inHighlight = false;
        boolean previousBlank = true;
        for (String line : body.split("(?<=\n)")) {
            String text = line.stripTrailing();
            String ending = line.substring(text.length());
            if (inHighlight) {
                if (shortcodes.closesHighlight(text)) {
                    inHighlight = false;
                    out.append("```").append(ending);
                } else {
                    out.append(shortcodes.convert(line, true));
                }
                previousBlank = text.isBlank();
                continue;
            }
            if (FENCE.matcher(text).find()) {
                inFence = !inFence;
            }
            String fence = inFence ? null : shortcodes.opensHighlight(text);
            Matcher heading = inFence ? null : HEADING.matcher(text);
            if (fence != null) {
                inHighlight = true;
                out.append(fence).append(ending);
            } else if (heading != null && heading.matches()) {
                String title = heading.group(2);
                Matcher id = ID.matcher(heading.group(3));
                if (id.find() && !id.group(1).equals(autoId(title))) {
                    out.append(previousBlank ? "" : "\n").append("<a id=\"").append(id.group(1)).append("\"></a>\n\n");
                }
                out.append(shortcodes.convert(heading.group(1) + " " + title + ending, false));
            } else {
                out.append(shortcodes.convert(line, inFence));
            }
            previousBlank = text.isBlank();
        }
        return out.toString();
    }

    static String escape(String text) {
        return QUTE_SYNTAX.matcher(text).replaceAll("$1\\\\{");
    }

    /**
     * @return the id Roq gives a heading: its text in lower case, without punctuation, and with a hyphen for each space
     */
    private static String autoId(String title) {
        return title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}\\s_-]", "").trim().replaceAll("\\s+", "-");
    }
}
