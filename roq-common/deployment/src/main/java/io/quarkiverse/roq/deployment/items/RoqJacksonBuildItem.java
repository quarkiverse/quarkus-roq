package io.quarkiverse.roq.deployment.items;

import io.quarkiverse.roq.RoqJacksonSettings;
import io.quarkus.builder.item.SimpleBuildItem;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;

public final class RoqJacksonBuildItem extends SimpleBuildItem {

    private final JsonMapper jsonMapper;
    private final YAMLMapper yamlMapper;
    private final RoqJacksonSettings settings;

    public RoqJacksonBuildItem(JsonMapper jsonMapper, YAMLMapper yamlMapper, RoqJacksonSettings settings) {
        this.jsonMapper = jsonMapper;
        this.yamlMapper = yamlMapper;
        this.settings = settings;
    }

    /** The settings both mappers were built with, to build matching mappers at runtime. */
    public RoqJacksonSettings getSettings() {
        return settings;
    }

    public JsonMapper getJsonMapper() {
        return jsonMapper;
    }

    public YAMLMapper getYamlMapper() {
        return yamlMapper;
    }
}
