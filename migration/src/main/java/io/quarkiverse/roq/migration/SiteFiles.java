package io.quarkiverse.roq.migration;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import io.quarkiverse.roq.migration.engine.MigrationReport;

/**
 * File operations that site migrators need when moving a site into the Roq layout.
 */
public final class SiteFiles {

    /**
     * A .gitignore line for the public/ folder at the top, where static site generators build the site.
     */
    public static final Pattern BUILD_OUTPUT = Pattern.compile("\\s*/?public(/\\**)?\\s*");
    public static final Pattern TARGET = Pattern.compile("\\s*/?target/?\\s*");

    private SiteFiles() {
    }

    /**
     * Sites of other generators ignore public/, where they build the site; in Roq it has the site's static files, which
     * must be committed, and the site is built in target/.
     */
    public static void ignoreRoqOutput(Path dir, MigrationReport report) throws IOException {
        Path gitignore = dir.resolve(".gitignore");
        List<String> lines = Files.exists(gitignore) ? Files.readAllLines(gitignore) : List.of();
        List<String> kept = new ArrayList<>(lines.stream().filter(line -> !BUILD_OUTPUT.matcher(line).matches()).toList());
        List<String> changes = new ArrayList<>();
        if (kept.size() < lines.size()) {
            changes.add("stopped it ignoring public/, which has the site's static files in Roq rather than the built site");
        }
        if (kept.stream().noneMatch(line -> TARGET.matcher(line).matches())) {
            kept.addAll(List.of("", "# Roq builds the site in target/", "target/"));
            changes.add("made it ignore target/, where Roq builds the site");
        }
        if (!changes.isEmpty()) {
            Files.writeString(gitignore, String.join("\n", kept).strip() + "\n");
            report.info("Updated .gitignore: " + String.join(", and ", changes));
        }
    }

    /**
     * Move every file under {@code source} to the same relative path under {@code target}, merging with what is
     * already there, then delete {@code source}.
     */
    public static void moveTree(Path source, Path target) throws IOException {
        if (!Files.isDirectory(source)) {
            return;
        }
        for (Path file : files(source, p -> true)) {
            Path destination = target.resolve(source.relativize(file).toString());
            Files.createDirectories(destination.getParent());
            Files.move(file, destination, StandardCopyOption.REPLACE_EXISTING);
        }
        deleteTree(source);
    }

    /**
     * Copy every file under {@code source} to the same relative path under {@code target}.
     */
    public static void copyTree(Path source, Path target) throws IOException {
        if (!Files.isDirectory(source)) {
            return;
        }
        for (Path file : files(source, p -> true)) {
            Path destination = target.resolve(source.relativize(file).toString());
            Files.createDirectories(destination.getParent());
            Files.copy(file, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        Files.walkFileTree(dir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException exc) throws IOException {
                if (exc != null) {
                    throw exc;
                }
                Files.delete(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /**
     * @return {@code file} relative to {@code dir}, with {@code /} separators on every OS, for messages to the user
     */
    public static String relativePath(Path dir, Path file) {
        return dir.relativize(file).toString().replace('\\', '/');
    }

    /**
     * @return the regular files under {@code dir} that match, sorted; empty if {@code dir} is not a directory
     */
    public static List<Path> files(Path dir, Predicate<Path> filter) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.walk(dir)) {
            return paths.filter(Files::isRegularFile).filter(filter).sorted().toList();
        }
    }
}
