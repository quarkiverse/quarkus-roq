package io.quarkiverse.roq;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;

@QuarkusTest
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "Kroki is a Linux container, which the Windows CI cannot run")
public class RoqDiagramTest {

    @Test
    public void testDiagramAreGenerated() {
        String body = RestAssured.when().get("/posts/diagram-page/").then().statusCode(200).extract().asString();

        // Verify meta refresh tag exists
        Assertions.assertThat(body)
                .contains("<svg")
                .describedAs("Should have an svg tag");

        // Extract the meta refresh line
        Assertions.assertThat(body)
                .contains("data-diagram-type=\"MINDMAP\"")
                .describedAs("Should be a MINDMAP");
    }
}
