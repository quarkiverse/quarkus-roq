package io.quarkiverse.roq.migration.hugo;

import java.net.URI;
import java.text.Normalizer;
import java.util.Locale;

import io.quarkiverse.roq.migration.engine.MigrationException;
import io.quarkiverse.roq.migration.engine.ReferenceSite;
import io.quarkiverse.roq.migration.engine.SiteAnalysis;
import io.quarkiverse.roq.migration.engine.SiteMigrator;
import io.quarkiverse.roq.migration.engine.SiteType;
import io.quarkiverse.roq.migration.engine.SourceSite;
import io.quarkiverse.roq.migration.engine.TargetSite;

/**
 * Migrates a Hugo site to Roq.
 * <p>
 * It names the Roq project and, from {@code baseURL}, the site to compare the migrated one with, moves the pages and
 * static files into the Roq layout, converts the front matter, the configuration it needs to build, the Markdown and the
 * assets. The templates, shortcodes, menus and permalinks are still to do, and the migration says so.
 */
public class HugoMigrator extends SiteMigrator {

    /**
     * Set by {@link #analyze}: one migrator instance converts one site.
     */
    private HugoConfig config;

    @Override
    public SiteType type() {
        return SiteType.HUGO;
    }

    @Override
    protected void preflight(SourceSite source) throws MigrationException {
        if (HugoConfig.find(source) == null) {
            throw new MigrationException("No Hugo configuration file found in " + source.name());
        }
        if (source.contains("pom.xml", "quarkus-roq")) {
            throw new MigrationException("This site already has a Roq pom.xml; it looks converted already");
        }
    }

    @Override
    protected void analyze(SourceSite source, SiteAnalysis analysis) throws MigrationException {
        config = HugoConfig.read(source);
        String slug = slugify(config.title() != null ? config.title() : source.name());
        analysis.projectName((slug.isEmpty() ? slugify(source.name()) : slug) + "-website");
        if (config.publishedUrl() != null) {
            analysis.referenceSite(URI.create(config.publishedUrl()));
        }
    }

    @Override
    protected void restructure(TargetSite site) throws Exception {
        HugoContent.move(config, site);
        site.report().todo("Convert the Hugo templates, shortcodes, menus and permalinks: the migration has not "
                + "converted them yet");
    }

    @Override
    protected void convertFrontMatter(TargetSite site) throws Exception {
        HugoFrontMatter.convert(site);
    }

    @Override
    protected void convertConfig(TargetSite site) throws Exception {
        HugoSiteConfig.write(config, site);
    }

    /**
     * Nothing to convert yet.
     */
    @Override
    protected void convertTemplates(TargetSite site) {
    }

    @Override
    protected void convertContent(TargetSite site) throws Exception {
        HugoQuteSyntax.convert(site);
    }

    @Override
    protected void convertAssets(TargetSite site) throws Exception {
        HugoAssets.copy(site);
    }

    /**
     * Nothing to generate yet.
     */
    @Override
    protected void generateCode(TargetSite site) {
    }

    /**
     * Nothing to check yet.
     */
    @Override
    protected void checkResult(TargetSite site) {
    }

    /**
     * Nothing to compare yet: the site has no pages until the content is moved.
     */
    @Override
    protected void validate(TargetSite site, ReferenceSite reference) {
    }

    private static String slugify(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }
}
