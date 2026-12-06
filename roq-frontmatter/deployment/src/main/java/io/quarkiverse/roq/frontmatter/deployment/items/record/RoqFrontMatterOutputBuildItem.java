package io.quarkiverse.roq.frontmatter.deployment.items.record;

import java.util.Map;

import io.quarkus.builder.item.SimpleBuildItem;
import io.quarkus.runtime.RuntimeValue;

public final class RoqFrontMatterOutputBuildItem extends SimpleBuildItem {

    private final Map<String, String> pageIdsByPath;
    private final RuntimeValue<Map<String, String>> recordedPageIdsByPath;

    /**
     * @param pageIdsByPath the routed page ids by resource path
     * @param recordedPageIdsByPath the same map for recorders, read at static init
     */
    public RoqFrontMatterOutputBuildItem(Map<String, String> pageIdsByPath,
            RuntimeValue<Map<String, String>> recordedPageIdsByPath) {
        this.pageIdsByPath = pageIdsByPath;
        this.recordedPageIdsByPath = recordedPageIdsByPath;
    }

    /**
     * The routed page ids by resource path, use {@link io.quarkiverse.roq.frontmatter.runtime.model.Site#page(String)} to
     * resolve the pages at runtime.
     */
    public Map<String, String> pageIdsByPath() {
        return pageIdsByPath;
    }

    /**
     * The routed page ids by resource path to pass to recorders (the map is too large to be recorded).
     */
    public RuntimeValue<Map<String, String>> recordedPageIdsByPath() {
        return recordedPageIdsByPath;
    }

}
