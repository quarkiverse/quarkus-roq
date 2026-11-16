package io.quarkiverse.roq.plugin.image.deployment;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusUnitTest;

/**
 * A literal source is always resolved at build time: {@code glob=true} on it is misleading and fails the build.
 */
public class RoqImageGlobLiteralTest {

    @RegisterExtension
    static final QuarkusUnitTest unitTest = new QuarkusUnitTest()
            .overrideConfigKey("quarkus.roq.resource-dir", "glob-literal-site")
            .overrideConfigKey("quarkus.qute.image.generate[0].glob", "**/*.jpg")
            .overrideConfigKey("quarkus.qute.image.generate[0].presets", "default")
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class).addAsResource("glob-literal-site"))
            .assertException(t -> {
                String messages = BuildFailures.messages(t);
                assertTrue(messages.contains("glob=true"), messages);
                assertTrue(messages.contains("literal"), messages);
                assertTrue(messages.contains("/images/photo.jpg"), messages);
            });

    @Test
    public void testGlobOnALiteralFailsTheBuild() {
        // the assertion is in assertException
    }
}
