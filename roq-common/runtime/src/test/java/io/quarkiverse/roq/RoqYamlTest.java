package io.quarkiverse.roq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RoqYamlTest {

    private static Object value(String yaml) {
        return ((Map<?, ?>) RoqYaml.load("v: " + yaml)).get("v");
    }

    @Test
    void readsYaml12CoreValues() {
        assertEquals(true, value("True"));
        assertEquals(false, value("FALSE"));
        assertNull(value("~"));
        assertNull(value("Null"));
        assertEquals(12, value("+12"));
        assertEquals(0.5, value(".5"));
        assertEquals(31, value("0x1F"));
        assertEquals(12, value("0o14"));
        assertEquals(14, value("014"));
        assertEquals(8, value("08"));
        assertEquals("08", value("\"08\""));
    }

    @ParameterizedTest
    @ValueSource(strings = { "yes", "No", "on", "OFF", "1_000", "0b101", "2024-01-02", "1:30" })
    void keepsAsText(String text) {
        assertEquals(text, value(text));
    }

    @Test
    void keysStayText() {
        assertEquals(Map.of("1.10", "a", "08", "b", "true", "c"), RoqYaml.load("1.10: a\n08: b\ntrue: c"));
    }

    @Test
    void mergesKeysAndResolvesAliases() {
        assertEquals(Map.of("base", Map.of("a", 1), "child", Map.of("a", 1, "b", 2), "same", Map.of("a", 1)),
                RoqYaml.load("base: &b\n  a: 1\nchild:\n  <<: *b\n  b: 2\nsame: *b"));
    }

    @Test
    void readsTheFirstDocument() {
        assertEquals(Map.of("a", 1), RoqYaml.load("a: 1\n---\nb: 2"));
        assertEquals(List.of(1, "x"), RoqYaml.load("- 1\n- x"));
        assertNull(RoqYaml.load(""));
        assertNull(RoqYaml.load("# only a comment"));
    }

    @Test
    void failsOnInvalidYaml() {
        assertThrows(IllegalArgumentException.class, () -> RoqYaml.load("a: [1"));
    }
}
