package io.quarkiverse.roq.deployment.items;

import io.quarkus.builder.item.MultiBuildItem;

/**
 * A resource containing serialized build-time data, intended for payloads too large for the
 * bytecode recorder's constant pool (65,535 entries). The data is stored as a generated classpath
 * resource and deserialized by a recorder at static init via {@link io.quarkiverse.roq.LargeRecords}.
 * <p>
 * A dedicated processor converts these items into the corresponding {@code GeneratedResourceBuildItem}.
 */
public final class LargeRecordBuildItem extends MultiBuildItem {

    private final String resourcePath;
    private final byte[] data;

    /**
     * @param resourcePath classpath resource path (e.g. {@code "roq-recorded/sources.ser"})
     * @param data serialized bytes, typically produced by {@link io.quarkiverse.roq.LargeRecords#serialize}
     */
    public LargeRecordBuildItem(String resourcePath, byte[] data) {
        this.resourcePath = resourcePath;
        this.data = data;
    }

    public String resourcePath() {
        return resourcePath;
    }

    public byte[] data() {
        return data;
    }
}
