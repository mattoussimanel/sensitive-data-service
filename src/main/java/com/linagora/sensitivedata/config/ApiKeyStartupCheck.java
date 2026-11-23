package com.linagora.sensitivedata.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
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
    private final ClientsProperties clients;

    public ApiKeyStartupCheck(final SecurityProperties properties) {
        this(properties, new ClientsProperties(null));
    }

    @Autowired
    public ApiKeyStartupCheck(final SecurityProperties properties, final ClientsProperties clients) {
        this.properties = properties;
        this.clients = clients;
    }

    /** The service is protected when the single key or the key of at least one client is set. */
    private boolean hasAKey() {
        return properties.isApiKeyRequired() || clients.clients().stream().anyMatch(ClientsProperties.Client::hasKey);
    }

    @PostConstruct
    void check() {
        if (hasAKey()) {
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
