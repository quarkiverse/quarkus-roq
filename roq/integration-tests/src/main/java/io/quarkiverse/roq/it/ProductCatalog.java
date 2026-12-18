package io.quarkiverse.roq.it;

import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

/**
 * Consumer of the data bean: templates read the products through it, so a test can replace the injected {@link Products}.
 */
@Named("catalog")
@ApplicationScoped
public class ProductCatalog {

    @Inject
    Products products;

    public List<Products.Product> items() {
        return products.products();
    }
}
