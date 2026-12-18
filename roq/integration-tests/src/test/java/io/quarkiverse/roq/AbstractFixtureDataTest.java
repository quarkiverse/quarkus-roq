package io.quarkiverse.roq;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import java.util.List;

import jakarta.annotation.Priority;
import jakarta.enterprise.inject.Alternative;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

import org.junit.jupiter.api.Test;

import io.quarkiverse.roq.it.Products;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.restassured.RestAssured;

/**
 * Shows how to replace a {@code @DataMapping} bean with fixture data using a CDI alternative declared on a test profile.
 */
public abstract class AbstractFixtureDataTest {

    @Test
    public void testPageUsesFixtureData() {
        RestAssured.when().get("/products/").then().statusCode(200).log().ifValidationFails()
                .body(containsString("Fixture Widget: 1"))
                .body(not(containsString("Real Widget")))
                .body(not(containsString("Real Gadget")));
    }

    public static class FixtureDataProfile implements QuarkusTestProfile {

        @Produces
        @Singleton
        @Alternative
        @Priority(1)
        Products products() {
            return new Products(List.of(new Products.Product("Fixture Widget", 1)));
        }
    }
}
