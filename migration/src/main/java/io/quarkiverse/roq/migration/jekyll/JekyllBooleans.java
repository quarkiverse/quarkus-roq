package io.quarkiverse.roq.migration.jekyll;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.composer.Composer;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.SequenceNode;
import org.snakeyaml.engine.v2.parser.ParserImpl;
import org.snakeyaml.engine.v2.scanner.StreamReader;

/**
 * Jekyll reads YAML 1.1, where an unquoted {@code yes/no/on/off} is a boolean. Roq reads YAML 1.2, where it is text,
 * so these values are rewritten to {@code true/false}. Keys, quoted values and block texts are left as they are.
 */
public final class JekyllBooleans {

    private static final Set<String> TRUE = Set.of("yes", "Yes", "YES", "on", "On", "ON");
    private static final Set<String> FALSE = Set.of("no", "No", "NO", "off", "Off", "OFF");
    private static final LoadSettings SETTINGS = LoadSettings.builder().setAllowDuplicateKeys(true).build();

    private JekyllBooleans() {
    }

    /**
     * @return the YAML with its boolean words rewritten, or unchanged when it is not valid YAML
     */
    public static String rewrite(String yaml) {
        // end offset (in code points) of each boolean word, last first
        final TreeMap<Integer, String> found = new TreeMap<>(Collections.reverseOrder());
        try {
            final Composer composer = new Composer(SETTINGS, new ParserImpl(SETTINGS, new StreamReader(SETTINGS, yaml)));
            final Set<Node> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            while (composer.hasNext()) {
                collect(composer.next(), seen, found);
            }
        } catch (YamlEngineException e) {
            return yaml;
        }
        final StringBuilder result = new StringBuilder(yaml);
        for (Map.Entry<Integer, String> word : found.entrySet()) {
            final int end = yaml.offsetByCodePoints(0, word.getKey());
            result.replace(end - word.getValue().length(), end, String.valueOf(TRUE.contains(word.getValue())));
        }
        return result.toString();
    }

    private static void collect(Node node, Set<Node> seen, Map<Integer, String> found) {
        if (!seen.add(node)) {
            return;
        }
        if (node instanceof MappingNode mapping) {
            mapping.getValue().forEach(tuple -> collect(tuple.getValueNode(), seen, found));
        } else if (node instanceof SequenceNode sequence) {
            sequence.getValue().forEach(item -> collect(item, seen, found));
        } else if (node instanceof ScalarNode scalar && scalar.isPlain()) {
            final String value = scalar.getValue();
            if (TRUE.contains(value) || FALSE.contains(value)) {
                scalar.getEndMark().ifPresent(mark -> found.put(mark.getIndex(), value));
            }
        }
    }
}
