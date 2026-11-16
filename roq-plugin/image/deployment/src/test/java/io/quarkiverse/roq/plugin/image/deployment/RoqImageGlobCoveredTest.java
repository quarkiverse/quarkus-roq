package io.quarkiverse.roq.plugin.image.deployment;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusUnitTest;

/**
 * With {@code glob=true} and a {@code generate} entry listing the preset, a loop over a bean builds: the usage
 * is skipped at build time and left to the render-time lookup (the integration tests render it).
 */
public class RoqImageGlobCoveredTest {

    @RegisterExtension
    static final QuarkusUnitTest unitTest = new QuarkusUnitTest()
            .overrideConfigKey("quarkus.roq.resource-dir", "glob-bean-site")
            .overrideConfigKey("quarkus.qute.image.generate[0].glob", "**/*.jpg")
            .overrideConfigKey("quarkus.qute.image.generate[0].presets", "default")
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(BeanImages.class)
                    .addAsResource("glob-bean-site"));

    @Test
    public void testBuildPasses() {
        // the assertion is the build itself
    }
}
