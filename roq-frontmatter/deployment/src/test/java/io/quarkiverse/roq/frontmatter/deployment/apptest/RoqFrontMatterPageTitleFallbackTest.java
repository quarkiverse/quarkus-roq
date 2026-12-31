package io.quarkiverse.roq.frontmatter.deployment.apptest;

import static org.hamcrest.Matchers.equalTo;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

/**
 * Site: {@code title-fallback-site} (resource)
 * <p>
 * Config: {@code site.page-title-fallback=pretty-file-name}
 * <p>
 * Features tested: pages and documents without a title are titled after their file name, with the same links.
 */
@DisplayName("Roq FrontMatter - Page title fallback from the file name")
public class RoqFrontMatterPageTitleFallbackTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .overrideConfigKey("quarkus.roq.resource-dir", "title-fallback-site")
            .overrideConfigKey("site.page-title-fallback", "pretty-file-name")
            .withApplicationRoot((jar) -> jar
                    .addAsResource("title-fallback-site"));

    @Test
    @DisplayName("Separators become spaces and the case is kept")
    public void testPage() {
        RestAssured.when().get("/some-page").then().statusCode(200).log().ifValidationFails()
                .body("html.head.title", equalTo("Some Page"));
    }

    @Test
    @DisplayName("The link is the one the page has without the fallback")
    public void testLinkIsNotAffected() {
        RestAssured.when().get("/my_favorite-beer").then().statusCode(200).log().ifValidationFails()
                .body("html.head.title", equalTo("My favorite beer"));
    }

    @Test
    @DisplayName("The date of a document file name is not part of the title")
    public void testDocument() {
        RestAssured.when().get("/posts/meet-the-code-theme").then().statusCode(200).log().ifValidationFails()
                .body("html.head.title", equalTo("Meet the code theme"));
    }

    @Test
    @DisplayName("An index file is titled after its directory")
    public void testIndexDocument() {
        RestAssured.when().get("/posts/dir-post").then().statusCode(200).log().ifValidationFails()
                .body("html.head.title", equalTo("Dir post"));
    }

    @Test
    @DisplayName("A title in the front matter wins")
    public void testFrontMatterTitleWins() {
        RestAssured.when().get("/").then().statusCode(200).log().ifValidationFails()
                .body("html.head.title", equalTo("Home"));
    }
}
