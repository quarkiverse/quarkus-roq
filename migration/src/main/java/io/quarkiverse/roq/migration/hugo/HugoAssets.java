package io.quarkiverse.roq.migration.hugo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.regex.Pattern;

import io.quarkiverse.roq.migration.SiteFiles;
import io.quarkiverse.roq.migration.engine.TargetSite;

/**
 * Brings the files in a Hugo site's {@code assets/} to where Roq serves them.
 * <p>
 * {@code assets/} is the input of Hugo Pipes, which publishes an image at its own path, and a page names it by that
 * path, as in {@code image: images/cover.jpg}. Roq finds it in {@code public/}, next to the static files, and those win
 * if both have the file. The stylesheets and scripts are built in Roq by the web bundler from {@code web/}, which this
 * migration does not convert yet.
 */
final class HugoAssets {

    private static final Pattern CODE = Pattern.compile(".*\\.(css|scss|sass|less|js|mjs|jsx|ts|tsx)",
            Pattern.CASE_INSENSITIVE);

    private HugoAssets() {
    }

    static void copy(TargetSite site) throws IOException {
        Path assets = site.dir().resolve("assets");
        Path publicDir = site.dir().resolve("public");
        int copied = 0;
        int code = 0;
        int links = 0;
        for (Path file : SiteFiles.files(assets, p -> true)) {
            if (Files.isSymbolicLink(file)) {
                links++;
                continue;
            }
            if (CODE.matcher(file.getFileName().toString()).matches()) {
                code++;
                continue;
            }
            Path target = publicDir.resolve(assets.relativize(file).toString());
            if (!Files.exists(target)) {
                Files.createDirectories(target.getParent());
                Files.copy(file, target, StandardCopyOption.COPY_ATTRIBUTES);
                copied++;
            }
        }
        if (copied > 0) {
            site.report().info("Copied " + copied + " files from assets/ to public/, where Roq serves the static files");
        }
        if (links > 0) {
            site.report().todo("Did not copy " + links + " symbolic links in assets/, which could point outside the site");
        }
        if (code > 0) {
            site.report().todo("Move the " + code + " stylesheets and scripts in assets/ to web/, where Roq's web bundler "
                    + "builds them: they were not copied");
        }
    }
}
