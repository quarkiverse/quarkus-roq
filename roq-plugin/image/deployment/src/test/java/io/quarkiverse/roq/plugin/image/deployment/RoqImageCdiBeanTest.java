package io.quarkiverse.roq.plugin.image.deployment;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusUnitTest;

/**
 * A loop over a CDI bean that is not a data file cannot be evaluated at build time (no container): the build
 * fails naming the namespace root, instead of warning and shipping a broken image.
 */
public class RoqImageCdiBeanTest {

    @RegisterExtension
    static final QuarkusUnitTest unitTest = new QuarkusUnitTest()
            .overrideConfigKey("quarkus.roq.resource-dir", "cdi-bean-site")
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(BeanImages.class)
                    .addAsResource("cdi-bean-site"))
            .assertException(t -> {
                String messages = BuildFailures.messages(t);
                assertTrue(messages.contains("Unresolvable image expression"), messages);
                assertTrue(messages.contains("cdi:beanImages"), messages);
            });

    @Test
    public void testBeanLoopFailsTheBuild() {
        // the assertion is in assertException
    }
}
