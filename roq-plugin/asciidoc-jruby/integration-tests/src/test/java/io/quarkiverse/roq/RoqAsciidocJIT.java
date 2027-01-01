package io.quarkiverse.roq;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.DisabledOnIntegrationTest;
import io.quarkus.test.junit.DisabledOnIntegrationTest.ArtifactType;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.restassured.RestAssured;

/**
 * Runs against the packaged app, where the site directory is the root of the jar.
 */
@QuarkusIntegrationTest
@DisabledOnIntegrationTest(forArtifactTypes = ArtifactType.NATIVE_BINARY)
public class RoqAsciidocJIT extends RoqAsciidocJTest {

    @Test
    public void testHostFileIsNotIncluded() {
        final String body = RestAssured.when().get("/guides/include-host-file/").then().statusCode(200).extract().asString();
        assertThat(body).contains("The page is rendered.");
        assertThat(body).doesNotContain("localhost");
    }
}
