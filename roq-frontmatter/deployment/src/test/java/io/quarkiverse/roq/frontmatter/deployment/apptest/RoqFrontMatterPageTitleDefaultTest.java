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
 * Config: default
 * <p>
 * Features tested: pages and documents without a title are titled with their source path.
 */
@DisplayName("Roq FrontMatter - Default page title fallback")
public class RoqFrontMatterPageTitleDefaultTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .overrideConfigKey("quarkus.roq.resource-dir", "title-fallback-site")
            .withApplicationRoot((jar) -> jar
                    .addAsResource("title-fallback-site"));

    @Test
    public void testPage() {
        RestAssured.when().get("/some-page").then().statusCode(200).log().ifValidationFails()
                .body("html.head.title", equalTo("Some-Page.html"));
    }

    @Test
    public void testDocument() {
        RestAssured.when().get("/posts/meet-the-code-theme").then().statusCode(200).log().ifValidationFails()
                .body("html.head.title", equalTo("posts/2026-10-14-meet-the-code-theme.html"));
    }
}
