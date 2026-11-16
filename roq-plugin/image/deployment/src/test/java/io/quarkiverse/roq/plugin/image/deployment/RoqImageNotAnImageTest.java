package io.quarkiverse.roq.plugin.image.deployment;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusUnitTest;

/**
 * An expression that resolves to something other than an image path (a page object) on every page fails the
 * build with the type it resolved to, instead of looking up its {@code toString()} as a file.
 */
public class RoqImageNotAnImageTest {

    @RegisterExtension
    static final QuarkusUnitTest unitTest = new QuarkusUnitTest()
            .overrideConfigKey("quarkus.roq.resource-dir", "not-an-image-site")
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class).addAsResource("not-an-image-site"))
            .assertException(t -> {
                String messages = BuildFailures.messages(t);
                assertTrue(messages.contains("Unresolvable image expression"), messages);
                assertTrue(messages.contains("not an image path"), messages);
                assertTrue(messages.contains("DocumentPage"), messages);
            });

    @Test
    public void testPageObjectAsSourceFailsTheBuild() {
        // the assertion is in assertException
    }
}
