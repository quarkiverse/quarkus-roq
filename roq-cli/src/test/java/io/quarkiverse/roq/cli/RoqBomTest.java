package io.quarkiverse.roq.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.apache.maven.model.Model;
import org.apache.maven.model.Profile;
import org.junit.jupiter.api.Test;

import io.quarkus.maven.utilities.MojoUtils;

/**
 * Fails when a module of the build is missing from the Roq BOM (or when the BOM manages a module that is gone).
 */
public class RoqBomTest {

    private static final Path ROOT = Path.of("..").toAbsolutePath().normalize();

    /**
     * Modules which are not libraries to depend on in a Roq site. A new module has to be either added to
     * <code>bom/pom.xml</code> or listed here.
     */
    private static final Set<String> NOT_IN_BOM = Set.of(
            "roq-blog",
            "quarkus-roq-cli",
            "quarkus-roq-docs",
            "quarkus-roq-migration");

    @Test
    void bomManagesEveryRoqLibrary() throws IOException {
        Set<String> libraries = new TreeSet<>();
        for (Model module : modules(ROOT)) {
            String artifactId = module.getArtifactId();
            if ("jar".equals(module.getPackaging())
                    && !artifactId.endsWith("-integration-tests")
                    && !NOT_IN_BOM.contains(artifactId)) {
                libraries.add(artifactId);
            }
        }

        Model bom = MojoUtils.readPom(ROOT.resolve("bom/pom.xml").toFile());
        Set<String> managed = new TreeSet<>();
        bom.getDependencyManagement().getDependencies().stream()
                .filter(d -> RoqProjectCreator.ROQ_GROUP_ID.equals(d.getGroupId()))
                .forEach(d -> {
                    assertThat(d.getVersion()).as("version of %s in the BOM", d.getArtifactId())
                            .isEqualTo("${project.version}");
                    managed.add(d.getArtifactId());
                });

        assertThat(libraries).as("the modules of the build").isNotEmpty();
        assertThat(managed)
                .as("Roq artifacts managed in bom/pom.xml. Add the new module to the BOM (or to NOT_IN_BOM in this test "
                        + "when it is not a library), and remove the ones which are gone")
                .containsExactlyElementsOf(libraries);
    }

    private static List<Model> modules(Path dir) throws IOException {
        List<Model> result = new ArrayList<>();
        Path pom = dir.resolve("pom.xml");
        assertThat(pom).as("module declared in the build").isRegularFile();
        Model model = MojoUtils.readPom(pom.toFile());
        result.add(model);
        Set<String> children = new TreeSet<>(model.getModules());
        for (Profile profile : model.getProfiles()) {
            children.addAll(profile.getModules());
        }
        for (String child : children) {
            if (Files.isDirectory(dir.resolve(child))) {
                result.addAll(modules(dir.resolve(child)));
            }
        }
        return result;
    }
}
