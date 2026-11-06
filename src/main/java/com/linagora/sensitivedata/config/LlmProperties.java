package com.linagora.sensitivedata.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * LLM gateway configuration (prefix {@code llm}). The values come from environment variables
 * ({@code LLM_BASE_URL}, {@code LLM_API_KEY}, ...) and are never committed. The LLM is used only
 * when both the address and the key are set.
 */
@ConfigurationProperties(prefix = "llm")
public record LlmProperties(
        @DefaultValue("") String baseUrl,
        @DefaultValue("") String apiKey,
        @DefaultValue("mistral-large-3") String model,
        @DefaultValue("30") int timeoutSeconds,
        @DefaultValue("2000") int excerptChars) {

    private static final String DEFAULT_MODEL = "mistral-large-3";
    private static final int DEFAULT_TIMEOUT_SECONDS = 30;
    private static final int DEFAULT_EXCERPT_CHARS = 2000;

    /** Also applies the defaults when the record is built directly (tests). */
    public LlmProperties {
        baseUrl = baseUrl == null ? "" : baseUrl.trim();
        apiKey = apiKey == null ? "" : apiKey.trim();
        model = model == null || model.isBlank() ? DEFAULT_MODEL : model.trim();
        timeoutSeconds = timeoutSeconds <= 0 ? DEFAULT_TIMEOUT_SECONDS : timeoutSeconds;
        excerptChars = excerptChars <= 0 ? DEFAULT_EXCERPT_CHARS : excerptChars;
    }

    public boolean isConfigured() {
        return !baseUrl.isBlank() && !apiKey.isBlank();
    }

    /** Without the key: this object must be safe to print or log. */
    @Override
    public String toString() {
        return "LlmProperties[baseUrl=" + baseUrl + ", apiKey=" + (apiKey.isBlank() ? "<empty>" : "<hidden>")
                + ", model=" + model + ", timeoutSeconds=" + timeoutSeconds + ", excerptChars=" + excerptChars
                + "]";
    }
}
