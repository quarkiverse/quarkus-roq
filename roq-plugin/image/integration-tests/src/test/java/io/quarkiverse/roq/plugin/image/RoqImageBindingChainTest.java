package io.quarkiverse.roq.plugin.image;

import static io.quarkiverse.roq.plugin.image.Pages.generatedPaths;
import static io.quarkiverse.roq.plugin.image.Pages.get;
import static io.quarkiverse.roq.plugin.image.Pages.section;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;

/**
 * Image expressions reached through loops, lets, tag calls and data files are evaluated at build time for exactly
 * the values the page renders: a subset of a collection converts only that subset, a paginated listing converts
 * each page's own posts, and a bean-driven loop opts out with {@code glob=true}.
 */
@QuarkusTest
public class RoqImageBindingChainTest {

    static final Path BUILD_DIR = Path.of("target/qute-image");

    @Test
    public void testFeaturedSubsetThroughATagConvertsOnlyThatPost() throws IOException {
        // posts are newest first: featured(1) is Third, the only one with the featured-card preset (width 200)
        String featured = section(get("/chains/"), "featured");
        assertThat(featured).contains("alt=\"Third\"").contains("third-200-").doesNotContain("alt=\"First\"");
        assertThat(generatedFiles("first-200-")).isEmpty();
    }

    @Test
    public void testLetAliasOfThePageImage() {
        assertThat(section(get("/chains/"), "let")).contains("alt=\"Let\"").contains("chains-cover-300-");
    }

    @Test
    public void testLoopOverPageDataAsMethodArgument() {
        String body = section(get("/chains/"), "data-loop");
        assertThat(body).contains("gallery-a-250-").contains("gallery-b-250-");
    }

    @Test
    public void testDataFilesThroughTheCdiNamespace() {
        String body = section(get("/chains/"), "data-file");
        assertThat(body).contains("alt=\"Data A\"").contains("data-a-250-");
        assertThat(body).contains("alt=\"Profile\"").contains("data-profile-250-");
    }

    @Test
    public void testBeanLoopOptsOutWithGlob() {
        assertThat(section(get("/chains/"), "bean")).contains("alt=\"Dyn\"").contains("dyn-a-180-")
                .doesNotContain("glob=");
    }

    @Test
    public void testPaginatedListingConvertsEachPagesOwnPost() {
        String first = section(get("/paged/"), "paged");
        assertThat(first).contains("alt=\"Third\"").contains("third-150-").doesNotContain("first-150-");
        // one image on the page: the same path in src and srcset
        assertThat(generatedPaths(first).stream().distinct()).hasSize(1);
        String second = section(get("/paged/page2/"), "paged");
        assertThat(second).contains("alt=\"Second\"").contains("first-150-").doesNotContain("third-150-");
        String third = section(get("/paged/page3/"), "paged");
        assertThat(third).contains("alt=\"First\"").contains("first-150-");
    }

    @Test
    public void testRelativeValuesResolveAgainstEachRenderingPage() {
        // both posts list shot.jpg in their front matter, each with its own file: each page gets its own variants
        String first = section(get("/posts/first/"), "relative");
        String second = section(get("/posts/second/"), "relative");
        assertThat(first).contains("alt=\"Shot\"").contains("shot-120-");
        assertThat(second).contains("alt=\"Shot\"").contains("shot-120-");
        assertThat(generatedPaths(first)).isNotEmpty().doesNotContainAnyElementsOf(generatedPaths(second));
    }

    @Test
    public void testChainImagesAreServed() {
        for (String path : new String[] { "/chains/", "/paged/", "/paged/page2/" }) {
            for (String generated : generatedPaths(get(path))) {
                RestAssured.when().get(generated).then().statusCode(200);
            }
        }
    }

    static Stream<Path> generatedFiles(String prefix) throws IOException {
        assertThat(BUILD_DIR).isDirectory();
        try (Stream<Path> files = Files.walk(BUILD_DIR)) {
            return files.filter(p -> p.getFileName().toString().startsWith(prefix)).toList().stream();
        }
    }
}
