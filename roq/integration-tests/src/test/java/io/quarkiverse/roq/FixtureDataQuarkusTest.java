package io.quarkiverse.roq;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(AbstractFixtureDataTest.FixtureDataProfile.class)
public class FixtureDataQuarkusTest extends AbstractFixtureDataTest {
}
