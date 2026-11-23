package com.linagora.sensitivedata.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * D7: a service started without {@code API_KEY} says so in its log, and refuses to start when
 * {@code SECURITY_REQUIRE_API_KEY} is true. The key itself is never written anywhere.
 */
class ApiKeyStartupCheckTest {

    private static final String LOGGER = "com.linagora.sensitivedata.config.ApiKeyStartupCheck";

    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void captureLogs() {
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(LOGGER)).addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        ((Logger) LoggerFactory.getLogger(LOGGER)).detachAppender(logs);
    }

    @Test
    void withoutAKeyTheServiceStartsAndWarnsOnce() {
        new ApiKeyStartupCheck(new SecurityProperties("", false)).check();

        assertEquals(1, logs.list.size());
        assertEquals(Level.WARN, logs.list.get(0).getLevel());
        final String message = logs.list.get(0).getFormattedMessage();
        assertTrue(message.contains("API_KEY"), message);
        assertTrue(message.contains("SECURITY_REQUIRE_API_KEY"), "the warning says how to make it an error: " + message);
    }

    @Test
    void aBlankKeyCountsAsNoKey() {
        new ApiKeyStartupCheck(new SecurityProperties("   ", false)).check();

        assertEquals(1, logs.list.size());
    }

    @Test
    void withAKeyThereIsNothingToSayAndTheKeyIsNeverLogged() {
        new ApiKeyStartupCheck(new SecurityProperties("super-secret-key-123", false)).check();
        new ApiKeyStartupCheck(new SecurityProperties("super-secret-key-123", true)).check();

        assertTrue(logs.list.isEmpty(), "no log line when a key is set");
    }

    /** D10: the key of a client is a key: a service with clients is not open, so nothing to warn about. */
    @Test
    void theKeyOfAClientCountsAsAKey() {
        final ClientsProperties clients = new ClientsProperties(
                java.util.List.of(new ClientsProperties.Client("linshare", "k-linshare", null)));

        new ApiKeyStartupCheck(new SecurityProperties("", false), clients).check();
        new ApiKeyStartupCheck(new SecurityProperties("", true), clients).check();

        assertTrue(logs.list.isEmpty());
    }

    @Test
    void aClientWhoseKeyIsNotSetDoesNotMakeTheServiceProtected() {
        final ClientsProperties clients = new ClientsProperties(
                java.util.List.of(new ClientsProperties.Client("linshare", "", null)));

        new ApiKeyStartupCheck(new SecurityProperties("", false), clients).check();

        assertEquals(1, logs.list.size(), "still open: one warning");
        assertThrows(IllegalStateException.class,
                () -> new ApiKeyStartupCheck(new SecurityProperties("", true), clients).check());
    }

    @Test
    void withoutAKeyAndTheOptionTheServiceRefusesToStart() {
        final IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> new ApiKeyStartupCheck(new SecurityProperties("", true)).check());

        assertTrue(refused.getMessage().contains("SECURITY_REQUIRE_API_KEY"), refused.getMessage());
        assertTrue(refused.getMessage().contains("API_KEY"), refused.getMessage());
    }

    @Test
    void theOptionIsOffByDefault() {
        assertFalse(new SecurityProperties("", false).requireApiKey());
    }

    @Configuration
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Wiring {

        @Bean
        ApiKeyStartupCheck apiKeyStartupCheck(final SecurityProperties properties) {
            return new ApiKeyStartupCheck(properties);
        }
    }

    /** The property names of the configuration file: the environment variables map to these. */
    @Test
    void theApplicationDoesNotStartWhenTheOptionIsOnAndTheKeyIsMissing() {
        new ApplicationContextRunner().withUserConfiguration(Wiring.class)
                .withPropertyValues("security.require-api-key=true", "security.api-key=")
                .run(context -> assertNotNull(context.getStartupFailure()));
    }

    @Test
    void theApplicationStartsWhenTheOptionIsOnAndTheKeyIsSet() {
        new ApplicationContextRunner().withUserConfiguration(Wiring.class)
                .withPropertyValues("security.require-api-key=true", "security.api-key=a-key")
                .run(context -> assertEquals(null, context.getStartupFailure()));
    }

    @Test
    void theApplicationStartsWithoutKeyAndWithoutTheOption() {
        new ApplicationContextRunner().withUserConfiguration(Wiring.class)
                .run(context -> assertEquals(null, context.getStartupFailure()));
    }
}
