package com.linagora.sensitivedata.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

/**
 * Says at the start what the absence of {@code API_KEY} means: the two document routes are open to anyone who can
 * reach the port. By default it is a warning (the specification allows a service without authentication, behind
 * the company's own gateway); with {@code SECURITY_REQUIRE_API_KEY=true} the service refuses to start instead.
 * The key is never written to the log, nor is any part of it.
 */
@Component
public class ApiKeyStartupCheck {

    private static final Logger LOG = LoggerFactory.getLogger(ApiKeyStartupCheck.class);

    private final SecurityProperties properties;

    public ApiKeyStartupCheck(final SecurityProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void check() {
        if (properties.isApiKeyRequired()) {
            return;
        }
        if (properties.requireApiKey()) {
            throw new IllegalStateException("API_KEY is not set and SECURITY_REQUIRE_API_KEY is true: "
                    + "refusing to start a service that would be open. Set API_KEY, or set "
                    + "SECURITY_REQUIRE_API_KEY=false.");
        }
        LOG.warn("API_KEY is not set: POST /v1/analyze and POST /v1/redact are open to anyone who can reach this "
                + "port. Set API_KEY, or let only your gateway reach the service. Set SECURITY_REQUIRE_API_KEY=true "
                + "to refuse to start without a key.");
    }
}
