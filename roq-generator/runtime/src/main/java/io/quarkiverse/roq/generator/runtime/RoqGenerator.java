package io.quarkiverse.roq.generator.runtime;

import static io.quarkiverse.roq.generator.runtime.RoqSelection.prepare;
import static io.quarkiverse.roq.generator.runtime.StaticFile.FetchType.CLASSPATH;
import static io.quarkiverse.roq.generator.runtime.StaticFile.FetchType.FILE;
import static io.quarkiverse.tools.stringpaths.StringPaths.join;
import static io.quarkiverse.tools.stringpaths.StringPaths.toUnixPath;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import io.quarkus.arc.All;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.vertx.http.runtime.VertxHttpBuildTimeConfig;
import io.quarkus.vertx.http.runtime.VertxHttpConfig;
import io.smallrye.mutiny.Uni;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.file.FileSystem;
import io.vertx.core.http.HttpResponseExpectation;
import io.vertx.core.http.impl.MimeMapping;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.client.HttpResponse;
import io.vertx.ext.web.client.WebClient;

@ApplicationScoped
public class RoqGenerator implements Handler<RoutingContext> {

    private static final Logger LOGGER = Logger.getLogger(RoqGenerator.class);
    private static final double KIB = 1024;
    private static final double MIB = KIB * KIB;
    private static final long PROGRESS_INTERVAL_MS = 10_000;
    private final Instance<Vertx> vertx;
    private final RoqGeneratorConfig config;

    private final VertxHttpConfig httpConfiguration;

    private final VertxHttpBuildTimeConfig httpBuildTimeConfig;
    private final Map<String, StaticFile> staticFiles;
    private WebClient client;
    private final List<SelectedPath> selectedPaths;

    @Inject
    public RoqGenerator(final Instance<Vertx> vertx,
            final RoqGeneratorConfig config,
            VertxHttpConfig httpConfiguration,
            VertxHttpBuildTimeConfig httpBuildTimeConfig,
            @All final List<RoqSelection> selection) {
        this.vertx = vertx;
        this.config = config;
        this.httpConfiguration = httpConfiguration;
        this.httpBuildTimeConfig = httpBuildTimeConfig;
        this.staticFiles = ConfiguredPathsProvider.staticFiles();
        selectedPaths = prepare(config, selection);
    }

    public String outputDir() {
        return toUnixPath(join(ConfiguredPathsProvider.targetDir(), config.outputDir()));
    }

    private WebClient client() {
        if (client == null) {
            client = WebClient.create(vertx.get());
        }
        return client;
    }

    @Override
    public void handle(RoutingContext event) {
        generate().subscribe().with(t -> {
            event.response().setStatusCode(200);
            event.response().end("Exported in: " + outputDir());
        }, event::fail);
    }

    public Path generateBlocking() {
        return generate().await().atMost(Duration.ofSeconds(config.timeout()));
    }

    public Uni<Path> generate() {
        final FileSystem fs = vertx.get().fileSystem();
        final List<Uni<Void>> all = new ArrayList<>();
        final Path outputDir = Path.of(outputDir()).toAbsolutePath();
        final Stats stats = new Stats(selectedPaths.size());
        for (SelectedPath path : this.selectedPaths) {
            final long fileStart = System.nanoTime();
            all.add(fetchContent(path.path())
                    .onFailure().invoke(t -> stats.failedAttempts.incrementAndGet())
                    .onFailure()
                    .retry().atMost(config.requestRetry())
                    .onFailure().invoke(t -> stats.failures.incrementAndGet())
                    .chain(r -> {
                        final Path targetPath = outputDir.resolve(path.outputPath());
                        final Buffer content = r != null ? r : Buffer.buffer();
                        return Uni.createFrom()
                                .completionStage(() -> fs.mkdirs(targetPath.getParent().toString()).toCompletionStage())
                                .chain(() -> Uni.createFrom().completionStage(fs
                                        .writeFile(targetPath.toString(), content).toCompletionStage()))
                                .invoke(() -> {
                                    final long ms = (System.nanoTime() - fileStart) / 1_000_000;
                                    stats.record(path.outputPath(), content.length(), ms);
                                    final String formattableMessage = "Roq generated file %s";
                                    if (config.verbose()) {
                                        LOGGER.infof(formattableMessage, path.outputPath());
                                    } else {
                                        LOGGER.debugf(formattableMessage, path.outputPath());
                                    }
                                });
                    }));

        }

        return clearOutputDir(fs, outputDir)
                .invoke(() -> stats.timerId = vertx.get().setPeriodic(PROGRESS_INTERVAL_MS, id -> stats.logProgress()))
                .chain(() -> Uni.join().all(all).andFailFast().map(l -> outputDir))
                .invoke(() -> stats.log(outputDir))
                .onFailure().invoke(t -> stats.logFailure())
                .ifNoItem().after(Duration.ofSeconds(config.timeout()))
                .fail()
                .eventually(() -> {
                    if (stats.timerId != null) {
                        vertx.get().cancelTimer(stats.timerId);
                    }
                });
    }

    /** Kinds of generated files, as reported in the generation summary. */
    private enum FileKind {
        PAGES("pages"),
        CSS("css"),
        JS("js"),
        IMAGES("images"),
        FONTS("fonts"),
        FEEDS_DATA("feeds/data"),
        OTHER("other");

        private final String label;

        FileKind(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private static final class Stats {
        final long start = System.nanoTime();
        final int expected;
        final AtomicInteger completed = new AtomicInteger();
        volatile Long timerId;
        final AtomicInteger failedAttempts = new AtomicInteger();
        final AtomicInteger failures = new AtomicInteger();
        final AtomicLong bytes = new AtomicLong();
        final Map<FileKind, AtomicInteger> byType = new ConcurrentHashMap<>();
        final Map<String, Long> durations = new ConcurrentHashMap<>();

        Stats(int expected) {
            this.expected = expected;
        }

        void logProgress() {
            final int done = completed.get();
            LOGGER.infof("Roq generating... %d / %d files (%d%%)", done, expected,
                    expected == 0 ? 100 : done * 100 / expected);
        }

        void record(String outputPath, int size, long ms) {
            completed.incrementAndGet();
            bytes.addAndGet(size);
            byType.computeIfAbsent(typeOf(outputPath), k -> new AtomicInteger()).incrementAndGet();
            durations.put(outputPath, ms);
        }

        static FileKind typeOf(String outputPath) {
            final String mime = MimeMapping.getMimeTypeForFilename(outputPath);
            if (mime == null) {
                return FileKind.OTHER;
            }
            return switch (mime) {
                case "text/html" -> FileKind.PAGES;
                case "text/css" -> FileKind.CSS;
                case "text/javascript", "application/javascript" -> FileKind.JS;
                case "application/json", "application/xml", "text/xml", "text/plain", "application/rss+xml",
                        "application/atom+xml" ->
                    FileKind.FEEDS_DATA;
                default -> mime.startsWith("image/") ? FileKind.IMAGES
                        : mime.startsWith("font/") ? FileKind.FONTS : FileKind.OTHER;
            };
        }

        int retries() {
            return Math.max(0, failedAttempts.get() - failures.get());
        }

        void log(Path outputDir) {
            final int total = byType.values().stream().mapToInt(AtomicInteger::get).sum();
            final String breakdown = new TreeMap<>(byType).entrySet().stream()
                    .map(e -> e.getValue() + " " + e.getKey()).collect(Collectors.joining(", "));
            LOGGER.infof("Roq generated %d files (%s) in %d ms into %s [%s; %d retries, %d failures]", total,
                    humanSize(bytes.get()), (System.nanoTime() - start) / 1_000_000, outputDir, breakdown,
                    retries(), failures.get());
            if (LOGGER.isDebugEnabled()) {
                LOGGER.debugf("Roq slowest files: %s", durations.entrySet().stream()
                        .sorted(Map.Entry.<String, Long> comparingByValue().reversed()).limit(10)
                        .map(e -> e.getKey() + " (" + e.getValue() + " ms)").collect(Collectors.joining(", ")));
            }
        }

        void logFailure() {
            LOGGER.warnf("Roq generation failed (%d retries, %d failed files, %d files written)", retries(),
                    failures.get(), byType.values().stream().mapToInt(AtomicInteger::get).sum());
        }
    }

    private static String humanSize(long bytes) {
        if (bytes < KIB) {
            return bytes + " B";
        }
        if (bytes < MIB) {
            return String.format("%.1f KiB", bytes / KIB);
        }
        return String.format("%.1f MiB", bytes / MIB);
    }

    private static Uni<Void> clearOutputDir(FileSystem fs, Path outputDir) {
        return Uni.createFrom().completionStage(() -> fs.exists(outputDir.toString()).compose(r -> {
            if (r) {
                return fs.deleteRecursive(outputDir.toString(), true);
            } else {
                return Future.succeededFuture();
            }
        }).toCompletionStage());
    }

    private Uni<Buffer> fetchContent(String path) {
        if (staticFiles.containsKey(path)) {
            final StaticFile staticFile = staticFiles.get(path);
            if (staticFile.type().equals(FILE)) {
                LOGGER.debugf("Roq is reading %s from file", path);
                return Uni.createFrom().completionStage(() -> vertx.get().fileSystem().readFile(staticFile.path())
                        .onComplete(r -> LOGGER.debugf("Roq successfully read file %s", path))
                        .toCompletionStage());
            } else if (staticFile.type().equals(CLASSPATH)) {
                LOGGER.debugf("Roq is reading %s from classpath", path);
                return Uni.createFrom().completionStage(
                        () -> vertx.get().executeBlocking(() -> getClasspathResourceContent(staticFile.path()), false)
                                .map(Buffer::buffer)
                                .onComplete(r -> LOGGER.debugf("Roq successfully read %s on classpath", path))
                                .toCompletionStage());
            }
        }

        final String fullPath = encode(join(httpBuildTimeConfig.rootPath(), path));
        LOGGER.debugf("Roq is reading %s from http", fullPath);
        return getSend(fullPath)
                .onFailure().invoke(t -> LOGGER.errorf(t, "Roq request failed %s", fullPath))
                .invoke(r -> LOGGER.debugf("Roq request completed %s", fullPath))
                .map(HttpResponse::bodyAsBuffer);
    }

    private Uni<HttpResponse<Buffer>> getSend(String path) {
        final String host;
        final int port;
        if (LaunchMode.current() == LaunchMode.TEST) {
            host = httpConfiguration.testHost().orElse(httpConfiguration.host());
            port = httpConfiguration.testPort();
        } else {
            host = httpConfiguration.host();
            port = httpConfiguration.port();
        }
        return Uni.createFrom().completionStage(() -> client().get(port, host, path)
                .send()
                .expecting(HttpResponseExpectation.status(200))
                .toCompletionStage());
    }

    public static String encode(String p) {
        int queryIndex = p.indexOf('?');
        String path = queryIndex >= 0 ? p.substring(0, queryIndex) : p;
        String query = queryIndex >= 0 ? p.substring(queryIndex + 1) : null;

        try {
            URI uri = new URI(null, null, path, null);
            if (query != null) {
                // We assume query is already encoded when it's there
                return uri.toASCIIString() + "?" + query;
            }
            return uri.toASCIIString();
        } catch (URISyntaxException e) {
            throw new RuntimeException(e);
        }

    }

    private byte[] getClasspathResourceContent(String resourceName) {
        URL resource = getClassLoader().getResource(resourceName);
        if (resource == null) {
            LOGGER.warnf("The resource '%s' does not exist on classpath", resourceName);
            return null;
        }
        try {
            try (InputStream inputStream = resource.openStream()) {
                return inputStream.readAllBytes();
            }
        } catch (IOException e) {
            LOGGER.error("Error while reading file from Classpath for path " + resourceName, e);
            return null;
        }
    }

    private ClassLoader getClassLoader() {
        ClassLoader cl = Thread.currentThread().getContextClassLoader();
        if (cl == null) {
            cl = getClass().getClassLoader();
        }
        if (cl == null) {
            cl = Object.class.getClassLoader();
        }
        return cl;
    }

}
