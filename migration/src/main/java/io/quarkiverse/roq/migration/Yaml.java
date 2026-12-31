package io.quarkiverse.roq.migration;

import java.util.Optional;

import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.composer.Composer;
import org.snakeyaml.engine.v2.constructor.StandardConstructor;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.Tag;
import org.snakeyaml.engine.v2.parser.ParserImpl;
import org.snakeyaml.engine.v2.scanner.StreamReader;
import org.snakeyaml.engine.v2.schema.CoreSchema;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads YAML with the same rules as Roq. Copy of Roq's {@code Yaml}, so that this tool does not depend on Roq.
 */
public final class Yaml {

    private static final JsonMapper MAPPER = new JsonMapper();
    private static final LoadSettings SETTINGS = LoadSettings.builder()
            .setSchema(new CoreSchema())
            .setAllowDuplicateKeys(true)
            .build();

    private Yaml() {
    }

    /**
     * @return the first document, a missing node when it is empty
     * @throws IllegalArgumentException when the YAML is not valid
     */
    public static JsonNode readTree(String yaml) {
        try {
            final Composer composer = new TextKeysComposer(yaml);
            return composer.hasNext()
                    ? MAPPER.valueToTree(
                            new StandardConstructor(SETTINGS).constructSingleDocument(Optional.of(composer.next())))
                    : MAPPER.missingNode();
        } catch (YamlEngineException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
    }

    // a key such as 1.10 or 08 would otherwise be read as a number and renamed to 1.1 or 8
    private static final class TextKeysComposer extends Composer {
        TextKeysComposer(String yaml) {
            super(SETTINGS, new ParserImpl(SETTINGS, new StreamReader(SETTINGS, yaml)));
        }

        @Override
        protected Node composeKeyNode(MappingNode node) {
            final Node key = super.composeKeyNode(node);
            if (key instanceof ScalarNode && !Tag.MERGE.equals(key.getTag())) {
                key.setTag(Tag.STR);
            }
            return key;
        }
    }
}
