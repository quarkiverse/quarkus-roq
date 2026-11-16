package io.quarkiverse.roq.plugin.image.deployment;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusUnitTest;

/**
 * A relative result is registered under the rendering page's template id. Pagination pages share that id: the
 * same value {@code ../first.jpg} resolves to {@code /first.jpg} from {@code /gal/} and to {@code /gal/first.jpg}
 * from {@code /gal/page2/}, two files for one key. The build fails naming them instead of registering one for both.
 */
public class RoqImageRelativeCollisionTest {

    @RegisterExtension
    static final QuarkusUnitTest unitTest = new QuarkusUnitTest()
            .overrideConfigKey("quarkus.roq.resource-dir", "relative-collision-site")
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class).addAsResource("relative-collision-site"))
            .assertException(t -> {
                String messages = BuildFailures.messages(t);
                assertTrue(messages.contains("../first.jpg"), messages);
                assertTrue(messages.contains("/first.jpg"), messages);
                assertTrue(messages.contains("/gal/first.jpg"), messages);
            });

    @Test
    public void testOneRelativeValueTwoFilesFailsTheBuild() {
        // the assertion is in assertException
    }
}
