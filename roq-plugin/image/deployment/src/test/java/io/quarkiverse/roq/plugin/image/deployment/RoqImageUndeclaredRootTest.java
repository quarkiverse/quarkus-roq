package io.quarkiverse.roq.plugin.image.deployment;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusUnitTest;

/**
 * A root that is neither declared, nor bound by a loop or let, nor a tag parameter cannot be followed: the build
 * fails with the scan's reason, instead of guessing what the name stands for.
 */
public class RoqImageUndeclaredRootTest {

    @RegisterExtension
    static final QuarkusUnitTest unitTest = new QuarkusUnitTest()
            .overrideConfigKey("quarkus.roq.resource-dir", "undeclared-root-site")
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class).addAsResource("undeclared-root-site"))
            .assertException(t -> {
                String messages = BuildFailures.messages(t);
                assertTrue(messages.contains("Unresolvable image expression"), messages);
                assertTrue(messages.contains("foo.cover"), messages);
                assertTrue(messages.contains("foo"), messages);
            });

    @Test
    public void testUndeclaredRootFailsTheBuild() {
        // the assertion is in assertException
    }
}
