package io.quarkiverse.roq.plugin.image.deployment;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusUnitTest;

/**
 * A loop over the page's own data ({@code page.data.photos}) whose values are bare attachment names
 * ({@code photo.src} is {@code a.jpg}) is followed at build time: the name is resolved against the page like a
 * relative literal, the attachment is found and the build passes.
 */
public class RoqImageDataRootTest {

    @RegisterExtension
    static final QuarkusUnitTest unitTest = new QuarkusUnitTest()
            .overrideConfigKey("quarkus.roq.resource-dir", "data-root-site")
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class).addAsResource("data-root-site"));

    @Test
    public void testBuildPasses() {
        // the assertion is the build itself
    }
}
