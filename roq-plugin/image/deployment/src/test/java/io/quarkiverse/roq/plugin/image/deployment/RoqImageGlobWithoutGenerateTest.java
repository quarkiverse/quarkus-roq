package io.quarkiverse.roq.plugin.image.deployment;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusUnitTest;

/**
 * {@code glob=true} promises a {@code quarkus.qute.image.generate} entry for the preset: without any entry the
 * build fails naming the usage.
 */
public class RoqImageGlobWithoutGenerateTest {

    @RegisterExtension
    static final QuarkusUnitTest unitTest = new QuarkusUnitTest()
            .overrideConfigKey("quarkus.roq.resource-dir", "glob-bean-site")
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(BeanImages.class)
                    .addAsResource("glob-bean-site"))
            .assertException(t -> {
                String messages = BuildFailures.messages(t);
                assertTrue(messages.contains("glob=true"), messages);
                assertTrue(messages.contains("quarkus.qute.image.generate"), messages);
                assertTrue(messages.contains("{#img} at line 3"), messages);
            });

    @Test
    public void testGlobWithoutGenerateEntryFailsTheBuild() {
        // the assertion is in assertException
    }
}
