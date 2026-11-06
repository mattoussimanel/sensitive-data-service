package com.linagora.sensitivedata.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Address of the NER container (prefix {@code ner}). An empty address means the NER detector is
 * not configured and is reported as {@code unavailable}.
 */
@ConfigurationProperties(prefix = "ner")
public record NerProperties(
        @DefaultValue("") String baseUrl,
        @DefaultValue("30") int timeoutSeconds) {

    private static final int DEFAULT_TIMEOUT_SECONDS = 30;

    /** Also applies the defaults when the record is built directly (tests). */
    public NerProperties {
        baseUrl = baseUrl == null ? "" : baseUrl.trim();
        timeoutSeconds = timeoutSeconds <= 0 ? DEFAULT_TIMEOUT_SECONDS : timeoutSeconds;
    }

    public boolean isConfigured() {
        return !baseUrl.isBlank();
    }
}
