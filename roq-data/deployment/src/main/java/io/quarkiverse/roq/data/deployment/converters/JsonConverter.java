package io.quarkiverse.roq.data.deployment.converters;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import io.quarkiverse.roq.data.deployment.DataConverter;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.Json;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.CollectionType;
import tools.jackson.databind.type.MapType;

public class JsonConverter implements DataConverter {

    private final JsonMapper mapper;

    public JsonConverter(JsonMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Object convert(byte[] content) {
        return Json.decodeValue(Buffer.buffer(content));
    }

    @Override
    public <T> T convertToType(byte[] content, Class<T> clazz) throws IOException {
        final JavaType javaType = mapper.getTypeFactory().constructType(clazz);
        return mapper.readValue(content, javaType);
    }

    @Override
    public <T> List<T> convertToTypedList(byte[] content, Class<T> clazz) throws IOException {
        final CollectionType collectionType = mapper.getTypeFactory().constructCollectionType(List.class, clazz);
        return mapper.readValue(content, collectionType);
    }

    @Override
    public <T> Map<String, T> convertToTypedMap(byte[] content, Class<T> clazz) throws IOException {
        final MapType mapType = mapper.getTypeFactory().constructMapType(Map.class, String.class, clazz);
        return mapper.readValue(content, mapType);
    }
}
