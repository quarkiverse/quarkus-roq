package io.quarkiverse.roq.frontmatter.runtime.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LanguageTest {

    @Test
    void fromCodeIsExactAndNullSafe() {
        assertEquals("🇫🇷", Language.fromCode("fr").orElseThrow().flag());
        assertEquals("Français", Language.fromCode("fr").orElseThrow().label());
        assertEquals("English", Language.fromCode("en").orElseThrow().label());
        assertEquals("Français", Translation.resolveLabel("fr"));
        assertTrue(Language.fromCode("FR").isEmpty());
        assertTrue(Language.fromCode("xx").isEmpty());
        assertTrue(Language.fromCode(null).isEmpty());
    }
}
