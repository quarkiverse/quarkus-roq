package io.quarkiverse.roq.frontmatter.deployment.apptest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

/**
 * Site: seo-canonical-site (pages with an external canonical, a site path canonical and no canonical)
 * <p>
 * Features tested: the {@code canonical} front matter key drives {@code page.canonicalUrl}, {@code page.isCanonical}
 * and the {@code rel="canonical"}, {@code og:url} and {@code twitter:url} tags rendered by {@code {#seo}}.
 */
@DisplayName("Roq FrontMatter - SEO canonical url")
public class RoqFrontMatterSeoCanonicalTest {

    private static final String ORIGINAL = "https://example.org/original-post";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .overrideConfigKey("quarkus.roq.resource-dir", "seo-canonical-site")
            .overrideConfigKey("site.url", "https://my-site.org/")
            .withApplicationRoot((jar) -> jar
                    .addAsResource("seo-canonical-site"));

    @Test
    @DisplayName("An external canonical replaces the page url in the SEO url tags")
    public void testExternalCanonical() {
        RestAssured.when().get("/republished/").then().statusCode(200).log().ifValidationFails()
                .body(containsString("<p class=\"canonical\">" + ORIGINAL + "|false</p>"))
                .body(containsString("<link rel=\"canonical\" href=\"" + ORIGINAL + "\" />"))
                .body(containsString("<meta property=\"og:url\" content=\"" + ORIGINAL + "\" />"))
                .body(containsString("<meta name=\"twitter:url\" content=\"" + ORIGINAL + "\">"))
                .body(not(containsString("href=\"https://my-site.org/republished/\"")));
    }

    @Test
    @DisplayName("A canonical path is resolved from the site root")
    public void testSitePathCanonical() {
        RestAssured.when().get("/site-path/").then().statusCode(200).log().ifValidationFails()
                .body(containsString("<p class=\"canonical\">https://my-site.org/other-page/|false</p>"))
                .body(containsString("<link rel=\"canonical\" href=\"https://my-site.org/other-page/\" />"));
    }

    @Test
    @DisplayName("A canonical path without a leading slash is also resolved from the site root")
    public void testRelativePathCanonical() {
        RestAssured.when().get("/relative-path/").then().statusCode(200).log().ifValidationFails()
                .body(containsString("<p class=\"canonical\">https://my-site.org/other-page/|false</p>"));
    }

    @Test
    @DisplayName("A canonical naming the page url without its trailing slash keeps the page canonical")
    public void testSelfCanonicalWithoutTrailingSlash() {
        RestAssured.when().get("/self-no-slash/").then().statusCode(200).log().ifValidationFails()
                .body(containsString("<p class=\"canonical\">https://my-site.org/self-no-slash|true</p>"));
    }

    @Test
    @DisplayName("Without canonical, the page url is used, also when seoUrl is called without it")
    public void testDefaultCanonical() {
        RestAssured.when().get("/own/").then().statusCode(200).log().ifValidationFails()
                .body(containsString("<p class=\"canonical\">https://my-site.org/own/|true</p>"))
                .body(containsString("<link rel=\"canonical\" href=\"https://my-site.org/own/\" />"))
                .body(matchesPattern(
                        "(?s).*<div class=\"direct\">\\s*<!-- SEO URL -->\\s*<link rel=\"canonical\" href=\"https://my-site.org/own/\" />.*"));
    }
}
