package io.quarkiverse.roq.plugin.image.deployment;

import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;

/** A bean the build cannot evaluate: not a data file, reached as {@code cdi:beanImages} in the fixtures. */
@ApplicationScoped
@Named("beanImages")
public class BeanImages {

    public List<String> list() {
        return List.of("/images/photo.jpg");
    }
}
