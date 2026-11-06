package com.linagora.sensitivedata.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LlmPropertiesTest {

    private static LlmProperties with(final String baseUrl, final String apiKey) {
        return new LlmProperties(baseUrl, apiKey, "mistral-large-3", 30, 2000);
    }

    @Test
    void isNotConfiguredWithEmptyValues() {
        assertFalse(with("", "").isConfigured());
    }

    @Test
    void isNotConfiguredWithOnlyAUrl() {
        assertFalse(with("https://gateway.example/v1", "").isConfigured());
    }

    @Test
    void isNotConfiguredWithOnlyAKey() {
        assertFalse(with("", "secret").isConfigured());
    }

    @Test
    void isConfiguredWithUrlAndKey() {
        assertTrue(with("https://gateway.example/v1", "secret").isConfigured());
    }

    @Test
    void defaultsAreThoseOfTheDesign() {
        final LlmProperties defaults = new LlmProperties(null, null, null, 0, 0);

        assertEquals("mistral-large-3", defaults.model());
        assertEquals(30, defaults.timeoutSeconds());
        assertEquals(2000, defaults.excerptChars());
        assertFalse(defaults.isConfigured());
    }

    @Test
    void theKeyNeverAppearsInToString() {
        final String text = with("https://gateway.example/v1", "very-secret-key").toString();

        assertFalse(text.contains("very-secret-key"));
        assertTrue(text.contains("mistral-large-3"));
    }
}
