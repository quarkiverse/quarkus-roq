package io.quarkiverse.roq.frontmatter.runtime;

import static io.quarkiverse.roq.frontmatter.runtime.RoqFrontMatterKeys.readBoolean;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.vertx.core.json.JsonObject;

class RoqFrontMatterKeysTest {

    @Test
    void readsBooleans() {
        assertTrue(readBoolean(new JsonObject().put("draft", true), "draft", false));
        assertFalse(readBoolean(new JsonObject().put("draft", false), "draft", true));
    }

    @ParameterizedTest
    @ValueSource(strings = { "true", "True", "yes", "Yes", "YES", "on", "On", " yes " })
    void readsTrueStrings(String value) {
        assertTrue(readBoolean(new JsonObject().put("draft", value), "draft", false));
    }

    @ParameterizedTest
    @ValueSource(strings = { "false", "FALSE", "no", "No", "off", "OFF" })
    void readsFalseStrings(String value) {
        assertFalse(readBoolean(new JsonObject().put("sitemap", value), "sitemap", true));
    }

    @Test
    void missingOrNullGivesTheDefault() {
        assertTrue(readBoolean(new JsonObject(), "sitemap", true));
        assertFalse(readBoolean(new JsonObject().putNull("draft"), "draft", false));
    }

    @Test
    void anythingElseFails() {
        final IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> readBoolean(new JsonObject().put("draft", "treu"), "draft", false));
        assertEquals("FrontMatter key 'draft' must be a boolean (true/false, yes/no or on/off), found: 'treu'",
                e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> readBoolean(new JsonObject().put("draft", 1), "draft", false));
    }

    @Test
    void asBooleanReadsTheSameValuesInTemplates() {
        assertTrue(RoqTemplateExtension.asBoolean(true));
        assertTrue(RoqTemplateExtension.asBoolean("Yes"));
        assertFalse(RoqTemplateExtension.asBoolean("off"));
        assertThrows(IllegalArgumentException.class, () -> RoqTemplateExtension.asBoolean("posts"));
    }
}
