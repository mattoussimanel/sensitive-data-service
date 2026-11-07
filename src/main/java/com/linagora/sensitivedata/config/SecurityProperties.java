package com.linagora.sensitivedata.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Optional protection of the two document routes (prefix {@code security}). When {@code apiKey} is
 * empty (the default) the service is open, for a deployment behind the company's own gateway; when
 * it is set, callers must send it in the {@code X-API-Key} header. The key comes from the
 * {@code API_KEY} environment variable and is never committed.
 */
@ConfigurationProperties(prefix = "security")
public record SecurityProperties(@DefaultValue("") String apiKey) {

    public SecurityProperties {
        apiKey = apiKey == null ? "" : apiKey.trim();
    }

    public boolean isApiKeyRequired() {
        return !apiKey.isBlank();
    }

    /** Without the key: this object must be safe to print or log. */
    @Override
    public String toString() {
        return "SecurityProperties[apiKey=" + (apiKey.isBlank() ? "<none>" : "<hidden>") + "]";
    }
}
