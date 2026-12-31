package io.quarkiverse.roq;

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

/**
 * Reads YAML with the standard YAML 1.2 rules (core schema): {@code True}, {@code ~}, {@code +12}, {@code .5} and
 * {@code 0x1F} are typed, where Jackson's YAML parser only knows the JSON spellings.
 * <p>
 * Jackson 3.1 ignores the schema of the load settings given to its YAML factory. From Jackson 3.2 it is applied, so
 * this class may be replaced by that option once Quarkus ships it (check that {@code 08} is read without error).
 */
public final class RoqYaml {

    private static final LoadSettings SETTINGS = LoadSettings.builder()
            .setSchema(new CoreSchema())
            .setAllowDuplicateKeys(true)
            .build();

    private RoqYaml() {
    }

    /**
     * @return the first document as maps, lists and scalars, or null when it is empty
     * @throws IllegalArgumentException when the YAML is not valid
     */
    public static Object load(String yaml) {
        try {
            final Composer composer = new TextKeysComposer(yaml);
            return composer.hasNext()
                    ? new StandardConstructor(SETTINGS).constructSingleDocument(Optional.of(composer.next()))
                    : null;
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
