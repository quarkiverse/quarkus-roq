package io.quarkiverse.roq.plugin.image.deployment;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.jboss.logging.Logger;

import io.quarkiverse.qute.web.image.deployment.items.QuteImageExpressionBuildItem;
import io.quarkiverse.qute.web.image.deployment.items.QuteImageProcessedBuildItem;
import io.quarkiverse.qute.web.image.deployment.items.QuteImageToProcessBuildItem;
import io.quarkiverse.qute.web.image.runtime.ImageConfig;
import io.quarkiverse.qute.web.image.runtime.ImageUtils;
import io.quarkiverse.qute.web.image.runtime.model.GeneratedImage;
import io.quarkiverse.qute.web.image.runtime.model.ImageTag;
import io.quarkiverse.qute.web.image.spi.items.ImagesDirBuildItem;
import io.quarkiverse.qute.web.image.spi.items.QuteImageTemplateLocationBuildItem;
import io.quarkiverse.roq.data.deployment.items.RoqDataBeanBuildItem;
import io.quarkiverse.roq.data.deployment.items.RoqDataJsonBuildItem;
import io.quarkiverse.roq.deployment.items.RoqProjectBuildItem;
import io.quarkiverse.roq.exception.RoqException;
import io.quarkiverse.roq.frontmatter.deployment.items.data.RoqFrontMatterLayoutTemplateBuildItem;
import io.quarkiverse.roq.frontmatter.deployment.items.data.RoqFrontMatterPageTemplateBuildItem;
import io.quarkiverse.roq.frontmatter.deployment.items.data.RoqFrontMatterRootUrlBuildItem;
import io.quarkiverse.roq.frontmatter.deployment.items.data.RoqFrontMatterStaticFileBuildItem;
import io.quarkiverse.roq.frontmatter.deployment.items.data.RoqFrontMatterUnpublishedFileBuildItem;
import io.quarkiverse.roq.frontmatter.deployment.items.record.RoqFrontMatterSiteModelBuildItem;
import io.quarkiverse.roq.frontmatter.runtime.config.RoqSiteConfig;
import io.quarkiverse.roq.frontmatter.runtime.model.Page;
import io.quarkiverse.roq.frontmatter.runtime.model.RoqUrl;
import io.quarkiverse.roq.frontmatter.runtime.model.Site;
import io.quarkiverse.roq.frontmatter.runtime.model.SourceFile;
import io.quarkiverse.roq.frontmatter.runtime.model.TemplateSource;
import io.quarkiverse.roq.generator.deployment.items.SelectedPathBuildItem;
import io.quarkiverse.roq.plugin.image.runtime.RoqImageConfig;
import io.quarkiverse.roq.plugin.image.runtime.RoqImageException;
import io.quarkiverse.roq.plugin.image.runtime.RoqImageNamespaceResolver;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.qute.Expression;
import io.quarkus.qute.Results;
import io.quarkus.qute.TemplateNode;
import io.quarkus.qute.deployment.EffectiveTemplatePathsBuildItem;
import io.quarkus.qute.deployment.TemplateExtensionMethodBuildItem;
import io.quarkus.qute.deployment.TemplatesAnalysisBuildItem;
import io.quarkus.qute.runtime.QuteConfig;

public class RoqPluginImageProcessor {

    private static final Logger LOGGER = Logger.getLogger(RoqPluginImageProcessor.class);
    private static final String FEATURE = "roq-plugin-image";

    @BuildStep
    FeatureBuildItem feature() {
        return new FeatureBuildItem(FEATURE);
    }

    @BuildStep
    void registerBeans(BuildProducer<AdditionalBeanBuildItem> additionalBeans) {
        additionalBeans.produce(AdditionalBeanBuildItem.unremovableOf(RoqImageNamespaceResolver.class));
    }

    /**
     * Literal absolute image paths resolve against the site's public and static directories, local and classpath:
     * {@code /images/photo.jpg} is {@code public/images/photo.jpg}, {@code /static/photo.png} is
     * {@code static/photo.png}. Page attachments and public images referenced through expressions
     * ({@code page.image}, {@code site.image}) are resolved by the build-time evaluation instead.
     */
    @BuildStep
    @SuppressWarnings("deprecation")
    void registerImageDirs(RoqSiteConfig config, RoqProjectBuildItem roqProject,
            BuildProducer<ImagesDirBuildItem> imageDirProducer) {
        if (!roqProject.isActive()) {
            return;
        }
        addLocalImageDir(imageDirProducer, roqProject, config.publicDir(), "");
        addLocalImageDir(imageDirProducer, roqProject, config.staticDir(), config.staticDir());
        imageDirProducer.produce(ImagesDirBuildItem.of(classpathDir(roqProject, config.publicDir())));
        imageDirProducer.produce(ImagesDirBuildItem.of(classpathDir(roqProject, config.staticDir()), config.staticDir()));
    }

    /**
     * Roq templates are generated under the build directory; relative literal image paths in a page or layout
     * resolve next to the real source instead. See the item's javadoc for why this is not
     * {@code TemplatePathBuildItem.source}.
     */
    @BuildStep
    @SuppressWarnings("deprecation")
    void declareTemplateLocations(RoqProjectBuildItem roqProject,
            List<RoqFrontMatterPageTemplateBuildItem> pages,
            List<RoqFrontMatterLayoutTemplateBuildItem> layouts,
            BuildProducer<QuteImageTemplateLocationBuildItem> locationProducer) {
        if (!roqProject.isActive()) {
            return;
        }
        for (RoqFrontMatterPageTemplateBuildItem page : pages) {
            declareTemplateLocation(locationProducer, roqProject, page.raw().templateSource());
        }
        for (RoqFrontMatterLayoutTemplateBuildItem layout : layouts) {
            declareTemplateLocation(locationProducer, roqProject, layout.raw().templateSource());
        }
    }

    /**
     * The source URI of a template: its file when the content is on disk, otherwise the classpath resource it was
     * read from (a {@code file:} URI under target/classes in dev and test, a {@code jar:} URI once packaged).
     */
    @SuppressWarnings("deprecation")
    private static void declareTemplateLocation(BuildProducer<QuteImageTemplateLocationBuildItem> producer,
            RoqProjectBuildItem roqProject, TemplateSource template) {
        SourceFile file = template.file();
        if (file == null || file.relativePath() == null) {
            return;
        }
        URI source = null;
        if (file.siteDirPath() != null && !file.siteDirPath().isBlank()) {
            Path local = Path.of(file.absolutePath());
            if (local.isAbsolute() && Files.isRegularFile(local)) {
                source = local.toUri();
            }
        }
        if (source == null) {
            String resource = roqProject.resolveRoqResourceSubDir(file.relativePath());
            URL url = Thread.currentThread().getContextClassLoader().getResource(resource);
            if (url != null) {
                try {
                    source = url.toURI();
                } catch (URISyntaxException e) {
                    return;
                }
            }
        }
        if (source != null) {
            producer.produce(new QuteImageTemplateLocationBuildItem(template.generatedQuteTemplateId(), source));
        }
    }

    /**
     * Image usages whose source is an expression are reported by qute-web for every template that renders them,
     * layouts and tags included, with the node to render to reach them under their real conditions (the enclosing
     * loop, condition or let, the tag call). The ones rendered by a page are evaluated here by rendering that node
     * with Qute against the page ({@code page} and {@code site}, the data files as {@code cdi:}), once per page (a
     * paginated template is one page per pagination page), and the files the usages resolve to are queued for
     * conversion under the path the expression produces at render time. A usage the build cannot resolve fails it,
     * unless it opted out with {@code glob=true} and a generate entry covers its preset. The rest (usages reported
     * for a layout or a tag itself) is rendered by nobody and skipped.
     */
    @BuildStep
    @SuppressWarnings("deprecation")
    void evaluateImageExpressions(RoqProjectBuildItem roqProject, ImageConfig imageConfig, QuteConfig quteConfig,
            EffectiveTemplatePathsBuildItem templatePaths,
            TemplatesAnalysisBuildItem analyses,
            List<QuteImageExpressionBuildItem> expressions,
            List<TemplateExtensionMethodBuildItem> extensionMethods,
            List<RoqDataJsonBuildItem> jsonData,
            List<RoqDataBeanBuildItem> beanData,
            Optional<RoqFrontMatterSiteModelBuildItem> siteModel,
            Optional<RoqFrontMatterRootUrlBuildItem> rootUrl,
            List<RoqFrontMatterStaticFileBuildItem> staticFiles,
            BuildProducer<QuteImageToProcessBuildItem> producer) {
        if (!roqProject.isActive() || siteModel.isEmpty() || rootUrl.isEmpty() || expressions.isEmpty()) {
            return;
        }
        final Site site = siteModel.get().site();
        final Map<String, List<Page>> pagesByTemplateId = pagesByTemplateId(siteModel.get());
        final Map<String, Object> data = new HashMap<>();
        jsonData.forEach(d -> data.put(d.getName(), d.getData()));
        beanData.forEach(d -> data.put(d.getName(), d.getData()));
        final Set<String> namespaces = analyses.getAnalysis().stream().flatMap(a -> a.expressions.stream())
                .map(Expression::getNamespace).filter(Objects::nonNull).collect(Collectors.toSet());
        final ImageExpressionEvaluator evaluator = new ImageExpressionEvaluator(quteConfig,
                templatePaths.getTemplatePaths(), namespaces, extensionMethods, data);
        final Queue queue = new Queue(filesByUrl(rootUrl.get(), staticFiles), producer);
        // the usages reached by rendering one node for one template: rendered once per page
        final Map<String, List<QuteImageExpressionBuildItem>> byScope = new LinkedHashMap<>();
        for (QuteImageExpressionBuildItem item : expressions) {
            if (pagesByTemplateId.containsKey(item.templateId())) {
                TemplateNode.Origin scope = item.scope();
                byScope.computeIfAbsent(item.templateId() + "|" + scope.getTemplateId() + ":" + scope.getLine() + ":"
                        + scope.getLineCharacterStart(), k -> new ArrayList<>()).add(item);
            }
        }
        for (List<QuteImageExpressionBuildItem> usages : byScope.values()) {
            final List<Page> pages = pagesByTemplateId.get(usages.get(0).templateId());
            boolean evaluate = false;
            for (QuteImageExpressionBuildItem item : usages) {
                if (imageConfig.preset(item.preset()).isEmpty()) {
                    throw new RoqImageException(RoqException.builder("Unknown image preset")
                            .detail("'%s' is not a configured preset, used by %s.".formatted(item.preset(),
                                    describe(List.of(item))))
                            .hint("Available presets (quarkus.qute.image.presets.*): %s"
                                    .formatted(String.join(", ", imageConfig.presets().keySet())))
                            .sourceInfo(pages.get(0).source().template().file().toSourceInfo()));
                }
                if (!item.glob()) {
                    evaluate = true;
                } else if (imageConfig.generate().stream().noneMatch(g -> g.presets().contains(item.preset()))) {
                    // opted out: a generate entry must produce the images, with this preset
                    throw new RoqImageException(RoqException.builder("Image expression opted out without a generate entry")
                            .detail(("%s declares glob=true with preset '%s', but no quarkus.qute.image.generate entry"
                                    + " lists that preset.").formatted(describe(List.of(item)), item.preset()))
                            .hint(("Add a quarkus.qute.image.generate[n].glob covering the images with presets=%s, or"
                                    + " drop glob=true so the build evaluates the expression.").formatted(item.preset()))
                            .sourceInfo(pages.get(0).source().template().file().toSourceInfo()));
                }
            }
            if (!evaluate) {
                continue;
            }
            // A node failing on every page rendering it is a broken expression; one failing on some pages only is
            // a page without that image. No value on any page (every loop empty) converts nothing.
            boolean resolved = false;
            boolean failed = false;
            String firstFailure = null;
            for (Page page : pages) {
                switch (evaluator.evaluate(usages.get(0).scope(), page, site)) {
                    case ImageExpressionEvaluator.Failed failure -> {
                        failed = true;
                        if (firstFailure == null) {
                            firstFailure = failure.message();
                        }
                    }
                    case ImageExpressionEvaluator.Rejected rejected -> {
                        // the model's own error, with the usages and the page it was evaluated for
                        RoqException cause = rejected.error();
                        throw new RoqImageException(RoqException.builder(cause.title())
                                .detail("%s Used by %s, evaluated for page '%s'.".formatted(cause.detail(),
                                        describe(usages), page.url()))
                                .hint(cause.hint())
                                .sourceInfo(page.source().template().file().toSourceInfo())
                                .cause(cause));
                    }
                    case ImageExpressionEvaluator.Values values -> {
                        resolved |= values.values().isEmpty();
                        for (ImageExpressionEvaluator.Recorded value : values.values()) {
                            if (value.glob()) {
                                continue;
                            }
                            String failure = queue.add(value, page, usages.get(0).templateId());
                            if (failure == null) {
                                resolved = true;
                            } else {
                                failed = true;
                                if (firstFailure == null) {
                                    firstFailure = failure;
                                }
                            }
                        }
                    }
                }
            }
            if (!resolved && failed) {
                throw new RoqImageException(RoqException.builder("Unresolvable image expression")
                        .detail("%s: %s".formatted(describe(usages), firstFailure))
                        .hint("Use a literal path, an expression over page, site or a data file (cdi:name) the build"
                                + " can evaluate, or glob=true with a quarkus.qute.image.generate entry producing the"
                                + " images.")
                        .sourceInfo(pages.get(0).source().template().file().toSourceInfo()));
            }
        }
        LOGGER.debugf("Evaluated %d image expression usages in %d scopes: %d images queued", expressions.size(),
                byScope.size(), queue.size());
    }

    /** The usages for messages: {@code 'post.cover' (preset card) in template 'x', {#img} at line 3 in tags/card.html}. */
    private static String describe(List<QuteImageExpressionBuildItem> usages) {
        return usages.stream().map(u -> "'%s' (preset %s) in template '%s', %s".formatted(u.srcExpression(), u.preset(),
                u.templateId(), u.origin())).collect(Collectors.joining("; "));
    }

    /**
     * The images queued for conversion, under the key the render-time lookup will ask for: the value as rendered.
     * A url or an absolute path is unique by itself; a relative path is resolved against the rendering page, as
     * the browser would, and registered for that page's template only.
     */
    private static final class Queue {

        private record Relative(Page page, String url) {
        }

        private final Map<String, RoqFrontMatterStaticFileBuildItem> filesByUrl;
        private final BuildProducer<QuteImageToProcessBuildItem> producer;
        private final Set<String> queued = new HashSet<>();
        // pagination pages share a template id: one relative value must not point to two files under one key
        private final Map<String, Relative> relatives = new HashMap<>();

        Queue(Map<String, RoqFrontMatterStaticFileBuildItem> filesByUrl,
                BuildProducer<QuteImageToProcessBuildItem> producer) {
            this.filesByUrl = filesByUrl;
            this.producer = producer;
        }

        int size() {
            return queued.size();
        }

        /** @return null when the value is an image (or none), else why it is not */
        String add(ImageExpressionEvaluator.Recorded recorded, Page page, String templateId) {
            final Object value = recorded.value();
            if (value instanceof Results.NotFound notFound) {
                return "'%s' at %s: %s".formatted(recorded.src(), at(recorded), notFound.asMessage());
            }
            if (value == null || value.toString().isBlank()) {
                return null;
            }
            if (!(value instanceof RoqUrl || value instanceof CharSequence)) {
                return "'%s' at %s resolves to a %s, not an image path".formatted(recorded.src(), at(recorded),
                        value.getClass().getSimpleName());
            }
            final String src = value.toString();
            final String preset = recorded.preset();
            if (ImageUtils.isRemote(src)) {
                // qute-web downloads it, see quarkus.qute.image.remote
                if (queued.add(src + "|" + preset)) {
                    producer.produce(QuteImageToProcessBuildItem.remote(src, preset));
                }
                return null;
            }
            if (RoqUrl.isFullPath(src)) {
                return null;
            }
            final boolean relative = value instanceof CharSequence && !src.startsWith("/");
            final String url = relative ? normalize(page.url().resolveAttachment(src)) : src;
            final RoqFrontMatterStaticFileBuildItem file = filesByUrl.get(url);
            if (file == null) {
                throw new RoqImageException(RoqException.builder("Image not found")
                        .detail("'%s' at %s resolves to '%s' for page '%s', but the site has no such file."
                                .formatted(recorded.src(), at(recorded), url, page.url()))
                        .hint("Check the image name, it must be a page attachment or a public file."));
            }
            final String key = (relative ? templateId : "") + "|" + src + "|" + preset;
            if (relative) {
                Relative other = relatives.putIfAbsent(key, new Relative(page, url));
                if (other != null && !other.url().equals(url)) {
                    throw new RoqImageException(RoqException.builder("Ambiguous relative image")
                            .detail(("'%s' at %s resolves to '%s', but to '%s' for page '%s' and to '%s' for page '%s':"
                                    + " the pages share the template '%s', the image would be looked up under one key.")
                                    .formatted(recorded.src(), at(recorded), src, other.url(), other.page().url(), url,
                                            page.url(), templateId))
                            .hint("Use a page or site image expression, or an absolute path."));
                }
            }
            if (queued.add(key)) {
                QuteImageToProcessBuildItem toProcess = file.isFile()
                        ? QuteImageToProcessBuildItem.of(src, preset, file.filePath())
                        : QuteImageToProcessBuildItem.of(src, preset, fileName(file.link()), file.content());
                producer.produce(relative ? toProcess.inTemplate(templateId) : toProcess);
            }
            return null;
        }

        private static String at(ImageExpressionEvaluator.Recorded recorded) {
            return "line %d of %s".formatted(recorded.origin().getLine(), recorded.origin().getTemplateId());
        }

        /** The url with its {@code ..} segments folded, as the browser requests it. */
        private static String normalize(RoqUrl url) {
            try {
                return new URI(null, null, url.toString(), null).normalize().getPath();
            } catch (URISyntaxException e) {
                return url.toString();
            }
        }
    }

    /**
     * The generated variants are selected for the static site, whatever the configured paths. Unless
     * {@code publish-originals} is on, the originals that were converted are kept out of the site. The original of a
     * usage is the static file its declared path points to: the url the host passed, an absolute path from the
     * site root, or a name next to the page the template belongs to. Sources used as they are (vectors, formats the
     * converter cannot read) have no variants and stay published.
     */
    @BuildStep
    void selectGeneratedImages(RoqProjectBuildItem roqProject, RoqImageConfig config,
            Optional<QuteImageProcessedBuildItem> processed,
            Optional<RoqFrontMatterSiteModelBuildItem> siteModel,
            Optional<RoqFrontMatterRootUrlBuildItem> rootUrl,
            List<RoqFrontMatterStaticFileBuildItem> staticFiles,
            BuildProducer<SelectedPathBuildItem> selectedPathProducer,
            BuildProducer<RoqFrontMatterUnpublishedFileBuildItem> unpublishedProducer) {
        if (!roqProject.isActive() || processed.isEmpty()) {
            return;
        }
        final Set<String> selected = new HashSet<>();
        for (ImageTag tag : processed.get().tags()) {
            for (GeneratedImage generated : tag.image().generated()) {
                if (selected.add(generated.outputPath())) {
                    selectedPathProducer.produce(new SelectedPathBuildItem(generated.outputPath(), null));
                }
            }
        }
        if (config.publishOriginals() || siteModel.isEmpty() || rootUrl.isEmpty()) {
            return;
        }
        final Map<String, List<Page>> pagesByTemplateId = pagesByTemplateId(siteModel.get());
        final Map<String, RoqFrontMatterStaticFileBuildItem> filesByUrl = filesByUrl(rootUrl.get(), staticFiles);
        final Set<String> unpublished = new HashSet<>();
        for (ImageTag tag : processed.get().tags()) {
            if (tag.image().passThrough() || tag.image().generated().isEmpty()) {
                continue;
            }
            RoqFrontMatterStaticFileBuildItem original = originalOf(tag, rootUrl.get(), pagesByTemplateId, filesByUrl);
            if (original != null && unpublished.add(original.link())) {
                unpublishedProducer.produce(new RoqFrontMatterUnpublishedFileBuildItem(original.link()));
            }
        }
        LOGGER.debugf("Selected %d generated images, unpublished %d converted originals", selected.size(),
                unpublished.size());
    }

    private static RoqFrontMatterStaticFileBuildItem originalOf(ImageTag tag, RoqFrontMatterRootUrlBuildItem rootUrl,
            Map<String, List<Page>> pagesByTemplateId, Map<String, RoqFrontMatterStaticFileBuildItem> filesByUrl) {
        String declared = tag.declaredPath();
        if (ImageUtils.isRemote(declared)) {
            // downloaded by qute-web: there is no original in the site
            return null;
        }
        if (declared.startsWith("/")) {
            // a url the host passed (root path included), else an absolute path from the site root
            RoqFrontMatterStaticFileBuildItem file = filesByUrl.get(declared);
            return file != null ? file : filesByUrl.get(RoqUrl.fromRoot(rootUrl.rootUrl(), declared).toString());
        }
        List<Page> pages = pagesByTemplateId.get(tag.templateId());
        if (pages == null || pages.isEmpty()) {
            return null;
        }
        return filesByUrl.get(pages.get(0).url().resolveAttachment(declared).toString());
    }

    private static Map<String, List<Page>> pagesByTemplateId(RoqFrontMatterSiteModelBuildItem siteModel) {
        Map<String, List<Page>> pagesByTemplateId = new HashMap<>();
        for (Page page : siteModel.allPages()) {
            pagesByTemplateId.computeIfAbsent(page.source().template().generatedQuteTemplateId(), k -> new ArrayList<>())
                    .add(page);
        }
        return pagesByTemplateId;
    }

    private static Map<String, RoqFrontMatterStaticFileBuildItem> filesByUrl(RoqFrontMatterRootUrlBuildItem rootUrl,
            List<RoqFrontMatterStaticFileBuildItem> staticFiles) {
        Map<String, RoqFrontMatterStaticFileBuildItem> filesByUrl = new HashMap<>();
        for (RoqFrontMatterStaticFileBuildItem file : staticFiles) {
            filesByUrl.put(RoqUrl.fromRoot(rootUrl.rootUrl(), file.link()).toString(), file);
        }
        return filesByUrl;
    }

    private static String fileName(String link) {
        return link.substring(link.lastIndexOf('/') + 1);
    }

    private static String classpathDir(RoqProjectBuildItem roqProject, String subDir) {
        return roqProject.isRoqResourcesInRoot() ? subDir : roqProject.resolveRoqResourceSubDir(subDir);
    }

    private static void addLocalImageDir(BuildProducer<ImagesDirBuildItem> producer,
            RoqProjectBuildItem roqProject, String subDir, String urlPrefix) {
        Path localDir = roqProject.fromLocalRoqDir(subDir);
        if (localDir != null && Files.isDirectory(localDir)) {
            producer.produce(ImagesDirBuildItem.of(urlPrefix, localDir));
        }
    }
}
