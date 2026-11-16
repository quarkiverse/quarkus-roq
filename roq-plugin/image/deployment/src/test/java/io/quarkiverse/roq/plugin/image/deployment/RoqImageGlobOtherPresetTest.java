package io.quarkiverse.roq.plugin.image.deployment;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusUnitTest;

/**
 * A {@code generate} entry that does not list the usage's preset can never satisfy the render-time lookup: the
 * build fails like with no entry at all.
 */
public class RoqImageGlobOtherPresetTest {

    @RegisterExtension
    static final QuarkusUnitTest unitTest = new QuarkusUnitTest()
            .overrideConfigKey("quarkus.roq.resource-dir", "glob-bean-site")
            .overrideConfigKey("quarkus.qute.image.presets.other.widths", "100")
            .overrideConfigKey("quarkus.qute.image.generate[0].glob", "**/*.jpg")
            .overrideConfigKey("quarkus.qute.image.generate[0].presets", "other")
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(BeanImages.class)
                    .addAsResource("glob-bean-site"))
            .assertException(t -> {
                String messages = BuildFailures.messages(t);
                assertTrue(messages.contains("glob=true"), messages);
                assertTrue(messages.contains("'default'"), messages);
                assertTrue(messages.contains("{#img} at line 3"), messages);
            });

    @Test
    public void testGlobEntryForAnotherPresetFailsTheBuild() {
        // the assertion is in assertException
    }
}
