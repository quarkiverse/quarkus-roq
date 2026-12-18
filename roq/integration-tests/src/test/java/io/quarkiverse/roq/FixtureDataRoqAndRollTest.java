package io.quarkiverse.roq;

import io.quarkiverse.roq.testing.RoqAndRoll;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@RoqAndRoll
@TestProfile(FixtureDataRoqAndRollTest.Profile.class)
public class FixtureDataRoqAndRollTest extends AbstractFixtureDataTest {

    public static class Profile extends FixtureDataProfile {
        @Override
        public String getConfigProfile() {
            return "roq-and-roll";
        }
    }
}
