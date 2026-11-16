package io.quarkiverse.roq.plugin.image.it;

import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;

/** Images only a bean knows: the build cannot evaluate them, the template opts out with {@code glob=true}. */
@ApplicationScoped
@Named("dynamicGallery")
public class DynamicGallery {

    public List<String> images() {
        return List.of("/images/dynamic/dyn-a.jpg");
    }
}
