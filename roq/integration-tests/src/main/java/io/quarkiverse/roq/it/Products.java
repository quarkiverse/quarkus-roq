package io.quarkiverse.roq.it;

import java.util.List;

import io.quarkiverse.roq.data.runtime.annotations.DataMapping;

@DataMapping(value = "products", type = DataMapping.Type.ARRAY_FILE)
public record Products(List<Product> products) {

    public record Product(String name, int price) {
    }
}
