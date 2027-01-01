package io.quarkiverse.roq.plugin.asciidoctorj.runtime;

import static io.quarkiverse.roq.plugin.asciidoctorj.runtime.AsciidoctorJConverter.PAGEDIR;
import static io.quarkiverse.roq.plugin.asciidoctorj.runtime.AsciidoctorJConverter.ROOTDIR;
import static org.asciidoctor.Options.BASEDIR;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.asciidoctor.SafeMode;
import org.asciidoctor.ast.Document;
import org.asciidoctor.extension.IncludeProcessor;
import org.asciidoctor.extension.PreprocessorReader;
import org.asciidoctor.log.LogRecord;
import org.asciidoctor.log.Severity;

import io.quarkiverse.tools.stringpaths.StringPaths;

public class AsciidocJInclude extends IncludeProcessor {
    private static final Pattern URL_PREFIX_PATTERN = Pattern.compile("^((https?|file|ftp|irc)://|mailto:)");
    private static final Pattern HEADING_PATTERN = Pattern.compile("^(=+)(\\s+.*)$");
    private static final Pattern TAG_START_PATTERN = Pattern.compile("^\\s*(?://|#|--|;;|<!--)\\s*tag::(\\S+?)\\[\\]");
    private static final Pattern TAG_END_PATTERN = Pattern.compile("^\\s*(?://|#|--|;;|<!--)\\s*end::(\\S+?)\\[\\]");

    public AsciidocJInclude() {
    }

    /**
     * Handles all include targets except external URLs.
     * This ensures cross-directory and classpath includes work for all file types,
     * since Roq loads AsciiDoc content as strings without file context.
     */
    @Override
    public boolean handles(String target) {
        return !URL_PREFIX_PATTERN.matcher(target).find();
    }

    @Override
    public void process(Document document, PreprocessorReader reader, String target, Map<String, Object> attributes) {
        long safeLevel = (Long) document.getOptions().get("safe");
        if (safeLevel >= SafeMode.SECURE.getLevel()) {
            throw new SecurityException("File includes are not allowed in SECURE mode.");
        }

        final String dir = reader.getDir();
        Charset charset = Charset.forName((String) document.getAttributes().getOrDefault("encoding", "UTF-8"));
        final Path rootDir = Path.of(document.getOptions().getOrDefault(ROOTDIR, "").toString());
        final Path baseDir = Path.of(document.getOptions().getOrDefault(BASEDIR, "").toString());
        // Includes are always relative to the page, even when base_dir is rooted at the site directory.
        final Path pageDir = Path.of(document.getOptions().getOrDefault(PAGEDIR, baseDir.toString()).toString());
        // In the top-level document the reader dir is base_dir itself; anywhere else it is the directory of
        // the file we are currently reading, which must keep winning so nested includes stay relative to it.
        final Path readerDir = Path.of(dir);
        final Path includeDir = readerDir.equals(baseDir) ? pageDir : pageDir.resolve(readerDir);
        Path targetPath = resolveTargetPath(includeDir, target);

        final boolean safe = safeLevel >= SafeMode.SAFE.getLevel();
        // The root dir of a site read from a jar is the root of that jar. As a filesystem path it contains every
        // file of the host, so it can't be the boundary: those includes are only looked up on the classpath.
        final boolean classpathOnly = safe && isFileSystemRoot(rootDir);
        final String resourcePath;
        if (classpathOnly) {
            Path sitePath = resolveSitePath(includeDir, target);
            if (sitePath.startsWith("..")) {
                throw outsideRootDir(rootDir, sitePath);
            }
            resourcePath = StringPaths.toUnixPath(sitePath.toString());
        } else {
            if (safe && !targetPath.startsWith(rootDir.normalize())) {
                throw outsideRootDir(rootDir, targetPath);
            }
            resourcePath = resolveResourcePath(targetPath, rootDir);
        }

        try (InputStream resource = Thread.currentThread().getContextClassLoader().getResourceAsStream(resourcePath)) {
            if (resource != null) {
                pushInclude(reader, new String(resource.readAllBytes(), charset), target, targetPath, attributes);
                return;
            }
        } catch (IOException e) {
            log(new LogRecord(Severity.ERROR, "Can't read '" + target + "'"));
            return;
        }

        if (classpathOnly || !Files.isRegularFile(targetPath)) {
            log(new LogRecord(Severity.ERROR, "Include file not found '" + target + "'"));
            return;
        }
        try {
            pushInclude(reader, Files.readString(targetPath, charset), target, targetPath, attributes);
        } catch (IOException e) {
            log(new LogRecord(Severity.ERROR, "Can't read '" + target + "'"));
        }

    }

    private void pushInclude(PreprocessorReader reader, String content, String target, Path targetPath,
            Map<String, Object> attributes) throws IOException {
        String tagsValue = resolveTagsValue(attributes);
        final String processedContent = String.join("\n", processInclude(content, attributes));

        if (tagsValue != null) {
            Set<String> availableTags = collectTagNames(content.lines().toList());
            for (String raw : tagsValue.split("[;,]")) {
                String tag = raw.trim();
                if (!tag.isEmpty() && !tag.startsWith("!") && !availableTags.contains(tag)) {
                    log(new LogRecord(Severity.WARN,
                            "Include tag '%s' not found in '%s'".formatted(tag, target)));
                }
            }
        }

        // The reader derives its dir from the `file` argument, and that dir is what the next level of
        // include:: resolves against. Passing `target` -- which is relative to the *including* file --
        // loses the directory after two levels of nesting: a.adoc includes sub/b.adoc (reader dir
        // becomes "sub", still right), b.adoc includes c.adoc (reader dir becomes "." because `target`
        // carries no directory of its own), and c.adoc's includes are then looked for in the top
        // directory instead of in sub/. Pass the resolved file, which is right at every depth, and
        // keep `target` as the displayed path.
        reader.pushInclude(
                processedContent,
                targetPath.toString(),
                target,
                1,
                attributes);
    }

    private static String resolveTagsValue(Map<String, Object> attrs) {
        if (attrs.containsKey("tag") && attrs.get("tag") instanceof String) {
            return (String) attrs.get("tag");
        }
        if (attrs.containsKey("tags") && attrs.get("tags") instanceof String) {
            return (String) attrs.get("tags");
        }
        return null;
    }

    public static Path resolveTargetPath(Path includeDir, String target) {
        Path p = Path.of(target);
        return (p.isAbsolute() ? p : includeDir.resolve(target)).normalize();
    }

    private static SecurityException outsideRootDir(Path rootDir, Path path) {
        return new SecurityException("Include path is outside the root dir ('%s'): '%s'".formatted(rootDir, path));
    }

    static boolean isFileSystemRoot(Path path) {
        return path.getRoot() != null && path.getNameCount() == 0;
    }

    /**
     * Resolves the target relative to the root of the site, when that root is a filesystem root. A target above the
     * site keeps its leading {@code ..}, which normalizing or relativizing the absolute path would drop.
     */
    static Path resolveSitePath(Path includeDir, String target) {
        Path path = includeDir.resolve(target);
        return path.getNameCount() == 0 ? Path.of("") : path.subpath(0, path.getNameCount()).normalize();
    }

    public static String resolveResourcePath(Path targetPath, Path rootDir) {
        String resolved = targetPath.startsWith(rootDir)
                ? rootDir.relativize(targetPath).toString()
                : targetPath.toString();
        return StringPaths.toUnixPath(resolved);
    }

    static Set<String> collectTagNames(List<String> lines) {
        Set<String> tags = new LinkedHashSet<>();
        for (String line : lines) {
            Matcher m = TAG_START_PATTERN.matcher(line);
            if (m.find()) {
                tags.add(m.group(1));
            }
        }
        return tags;
    }

    // The main entry point, based on the Ruby push_include logic
    static List<String> processInclude(String content, Map<String, Object> attrs) throws IOException {
        // 1. Handle encoding (applies to file reading, not in-memory)
        List<String> lines = content.lines().toList();

        // Handle tag/tag(s) extraction first, as in Ruby
        String tagsValue = resolveTagsValue(attrs);
        if (tagsValue != null) {
            lines = extractTags(lines, tagsValue);
        }

        // 3. Handle lines attribute (after tags, as in Ruby)
        if (attrs.containsKey("lines") && attrs.get("lines") instanceof String) {
            lines = extractLines(lines, (String) attrs.get("lines"));
        }

        // 4. Handle indent
        if (attrs.containsKey("indent") && attrs.get("indent") instanceof String) {
            int indent = Integer.parseInt((String) attrs.get("indent"));
            String pad = " ".repeat(indent);
            lines = lines.stream().map(line -> pad + line).toList();
        }

        return lines;
    }

    // Extract lines matching the given tag expression.
    // Supports standard AsciiDoc comment styles: //, #, --, ;;, <!--
    // Tags are separated by ";" or ",", and "!" negates (excludes) a tag.
    private static List<String> extractTags(List<String> lines, String tagsValue) {
        List<String> includeTags = new ArrayList<>();
        List<String> excludeTags = new ArrayList<>();

        for (String raw : tagsValue.split("[;,]")) {
            String tag = raw.trim();
            if (tag.isEmpty()) {
                continue;
            }
            if (tag.startsWith("!")) {
                excludeTags.add(tag.substring(1));
            } else {
                includeTags.add(tag);
            }
        }

        Set<String> activeTagStack = new LinkedHashSet<>();
        List<String> result = new ArrayList<>();

        for (String line : lines) {
            Matcher startMatcher = TAG_START_PATTERN.matcher(line);
            if (startMatcher.find()) {
                activeTagStack.add(startMatcher.group(1));
                continue;
            }
            Matcher endMatcher = TAG_END_PATTERN.matcher(line);
            if (endMatcher.find()) {
                activeTagStack.remove(endMatcher.group(1));
                continue;
            }

            boolean included = includeTags.isEmpty()
                    || activeTagStack.stream().anyMatch(includeTags::contains);
            boolean excluded = activeTagStack.stream().anyMatch(excludeTags::contains);

            if (included && !excluded) {
                result.add(line);
            }
        }

        return result;
    }

    // Extract specific lines or ranges, e.g. "1..3;5"
    private static List<String> extractLines(List<String> lines, String lineRanges) {
        Set<Integer> indices = new LinkedHashSet<>();
        for (String part : lineRanges.split("[;,]")) {
            part = part.trim();
            if (part.matches("\\d+")) {
                indices.add(Integer.parseInt(part) - 1);
            } else if (part.matches("\\d+\\.\\.\\d+")) {
                String[] range = part.split("\\.\\.");
                int start = Integer.parseInt(range[0]) - 1;
                int end = Integer.parseInt(range[1]) - 1;
                for (int i = start; i <= end; i++) {
                    indices.add(i);
                }
            }
        }
        List<String> result = new ArrayList<>();
        for (int idx : indices) {
            if (idx >= 0 && idx < lines.size()) {
                result.add(lines.get(idx));
            }
        }
        return result;
    }

    // Adjust section heading levels (e.g., = Foo → == Foo with leveloffset=+1)
    private static List<String> applyLevelOffset(List<String> lines, String leveloffset) {
        int offset = 0;
        if (leveloffset.startsWith("+") || leveloffset.startsWith("-")) {
            offset = Integer.parseInt(leveloffset);
        } else {
            offset = Integer.parseInt(leveloffset);
        }
        List<String> result = new ArrayList<>();
        Pattern heading = HEADING_PATTERN;
        for (String line : lines) {
            Matcher m = heading.matcher(line);
            if (m.matches()) {
                int level = m.group(1).length() + offset;
                level = Math.max(1, level);
                String newLine = "=".repeat(level) + m.group(2);
                result.add(newLine);
            } else {
                result.add(line);
            }
        }
        return result;
    }

}
