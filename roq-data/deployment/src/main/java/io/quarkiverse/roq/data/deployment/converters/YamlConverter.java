package io.quarkiverse.roq.data.deployment.converters;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import io.quarkiverse.roq.RoqYaml;
import io.quarkiverse.roq.data.deployment.DataConverter;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.type.CollectionType;
import tools.jackson.databind.type.MapType;
import tools.jackson.dataformat.yaml.YAMLMapper;

public class YamlConverter implements DataConverter {

    private final YAMLMapper mapper;

    public YamlConverter(YAMLMapper mapper) {
        this.mapper = mapper;
    }

    @SuppressWarnings("unchecked")
    @Override
    public Object convert(byte[] content) throws IOException {
        final Object root = load(content);
        if (root instanceof Map) {
            return new JsonObject(mapper.convertValue(root, Map.class));
        } else if (root instanceof List) {
            return new JsonArray(mapper.convertValue(root, List.class));
        } else {
            throw new IllegalStateException("Unsupported YAML root element type: "
                    + (root == null ? "empty" : root.getClass().getSimpleName()));
        }
    }

    private static Object load(byte[] content) {
        return RoqYaml.load(new String(content, StandardCharsets.UTF_8));
    }

    @Override
    public <T> T convertToType(byte[] content, Class<T> clazz) throws IOException {
        final JavaType javaType = mapper.getTypeFactory().constructType(clazz);
        return mapper.convertValue(load(content), javaType);
    }

    @Override
    public <T> List<T> convertToTypedList(byte[] content, Class<T> clazz) throws IOException {
        final CollectionType collectionType = mapper.getTypeFactory().constructCollectionType(List.class, clazz);
        return mapper.convertValue(load(content), collectionType);
    }

    @Override
    public <T> Map<String, T> convertToTypedMap(byte[] content, Class<T> clazz) throws IOException {
        final MapType mapType = mapper.getTypeFactory().constructMapType(Map.class, String.class, clazz);
        return mapper.convertValue(load(content), mapType);
    }

}
