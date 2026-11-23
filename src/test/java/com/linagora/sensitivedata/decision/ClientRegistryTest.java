package com.linagora.sensitivedata.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.linagora.sensitivedata.config.ClientsProperties;
import com.linagora.sensitivedata.config.SecurityProperties;
import com.linagora.sensitivedata.domain.Decision;
import com.linagora.sensitivedata.domain.Level;

/** D10, option A: one API key per client, which also says who the client is and which policy applies. */
class ClientRegistryTest {

    private static ClientsProperties.Client client(final String name, final String key) {
        return new ClientsProperties.Client(name, key, null);
    }

    private static ClientRegistry registry(final String legacyKey, final ClientsProperties.Client... clients) {
        return new ClientRegistry(new SecurityProperties(legacyKey, false), new ClientsProperties(List.of(clients)));
    }

    @Test
    void withoutAnyKeyTheServiceIsOpenAndEveryoneIsTheDefaultClient() {
        final ClientRegistry registry = registry("");

        assertFalse(registry.isEnforced());
        assertEquals("default", ClientRegistry.DEFAULT);
        assertEquals(Decision.block, registry.policyOf("default").forLevel(Level.HIGH));
    }

    @Test
    void theLegacySingleKeyIsTheDefaultClient() {
        final ClientRegistry registry = registry("old-key");

        assertTrue(registry.isEnforced());
        assertEquals(Optional.of("default"), registry.authenticate("old-key"));
        assertEquals(Optional.empty(), registry.authenticate("other"));
    }

    @Test
    void eachClientKeyGivesItsName() {
        final ClientRegistry registry = registry("", client("linshare", "key-ls"), client("twake", "key-tw"));

        assertTrue(registry.isEnforced());
        assertEquals(Optional.of("linshare"), registry.authenticate("key-ls"));
        assertEquals(Optional.of("twake"), registry.authenticate("key-tw"));
    }

    @Test
    void aWrongOrMissingKeyIsNobody() {
        final ClientRegistry registry = registry("", client("linshare", "key-ls"));

        assertEquals(Optional.empty(), registry.authenticate("nope"));
        assertEquals(Optional.empty(), registry.authenticate(""));
        assertEquals(Optional.empty(), registry.authenticate(null));
        assertEquals(Optional.empty(), registry.authenticate("key-l"), "a prefix of a key is not the key");
        assertEquals(Optional.empty(), registry.authenticate("key-lsx"));
    }

    /**
     * A client with an empty key is a mistake, never a door: a variable that is set but empty ({@code export X=}), or
     * {@code ${X:}} with an empty default, gives an empty key. The service must refuse to start (it used to start and
     * leave the client unable to log in, which hides the mistake), exactly as for the text {@code ${X}} of a variable
     * that is not set.
     */
    @Test
    void aClientWithAnEmptyOrBlankKeyRefusesTheStart() {
        for (final String key : new String[] { "", "   ", "\t" }) {
            final IllegalStateException refused = assertThrows(IllegalStateException.class,
                    () -> registry("", client("linshare", key), client("twake", "key-tw")));

            assertTrue(refused.getMessage().contains("linshare"), refused.getMessage());
        }
    }

    @Test
    void aClientWithoutAnyKeyAtAllRefusesTheStart() {
        assertThrows(IllegalStateException.class, () -> registry("", client("linshare", null)));
    }

    /** The three ways to get an empty key from the real configuration, each one stops the application. */
    @Test
    void anEmptyKeyFromTheRealConfigurationStopsTheApplication() {
        // ${VAR:} with an empty default, the variable not being set.
        new ApplicationContextRunner().withUserConfiguration(Wiring.class)
                .withPropertyValues("security.clients[0].name=linshare",
                        "security.clients[0].api-key=${A_VARIABLE_THAT_IS_NOT_SET_ANYWHERE:}")
                .run(context -> assertNotNull(context.getStartupFailure(), "${VAR:} gave an empty key"));
        // The variable is set, but empty (export VAR=).
        new ApplicationContextRunner().withUserConfiguration(Wiring.class)
                .withSystemProperties("AN_EMPTY_KEY_FOR_THE_TEST=")
                .withPropertyValues("security.clients[0].name=linshare",
                        "security.clients[0].api-key=${AN_EMPTY_KEY_FOR_THE_TEST}")
                .run(context -> assertNotNull(context.getStartupFailure(), "a variable set to nothing"));
        // The key is not written at all.
        new ApplicationContextRunner().withUserConfiguration(Wiring.class)
                .withPropertyValues("security.clients[0].name=linshare")
                .run(context -> assertNotNull(context.getStartupFailure(), "a client without a key"));
    }

    @Test
    void noEmptyOrBlankKeyEverAuthenticatesAClientThatHasARealKey() {
        final ClientRegistry registry = registry("", client("twake", "key-tw"));

        assertEquals(Optional.empty(), registry.authenticate(""));
        assertEquals(Optional.empty(), registry.authenticate("   "));
        assertEquals(Optional.empty(), registry.authenticate(null));
        assertEquals(Optional.of("twake"), registry.authenticate("key-tw"));
    }

    @Test
    void twoClientsWithTheSameKeyOrTheSameNameRefuseTheStart() {
        assertThrows(IllegalStateException.class,
                () -> registry("", client("a", "same"), client("b", "same")));
        assertThrows(IllegalStateException.class,
                () -> registry("", client("a", "k1"), client("a", "k2")));
        assertThrows(IllegalStateException.class,
                () -> registry("same", client("a", "same")), "the legacy key is a client too");
    }

    @Test
    void aClientNamedDefaultIsRefusedBecauseItWouldHideTheOpenService() {
        assertThrows(IllegalStateException.class, () -> registry("", client("default", "k")));
    }

    @Test
    void aClientNameIsAShortSafeWord() {
        assertThrows(IllegalStateException.class, () -> registry("", client("bad name!", "k")));
        assertThrows(IllegalStateException.class, () -> registry("", client("", "k")));
    }

    /**
     * Spring leaves a placeholder that has no value as it is: with {@code api-key: ${CLIENT_LINSHARE_KEY}} and the
     * variable not exported, the key would be the text "${CLIENT_LINSHARE_KEY}" itself, which anybody could send.
     * The service must refuse to start instead.
     */
    @Test
    void aKeyThatIsAVariableNotSetRefusesTheStart() {
        final IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> registry("", client("linshare", "${CLIENT_LINSHARE_KEY}")));

        assertTrue(refused.getMessage().contains("linshare"), refused.getMessage());
        assertFalse(refused.getMessage().contains("CLIENT_LINSHARE_KEY"), "the message names the client only");
    }

    @Configuration
    @EnableConfigurationProperties({ SecurityProperties.class, ClientsProperties.class })
    static class Wiring {

        @Bean
        ClientRegistry clientRegistry(final SecurityProperties security, final ClientsProperties clients) {
            return new ClientRegistry(security, clients);
        }
    }

    @Test
    void anUnsetVariableInTheConfigurationStopsTheApplicationForReal() {
        new ApplicationContextRunner().withUserConfiguration(Wiring.class)
                .withPropertyValues("security.clients[0].name=linshare",
                        "security.clients[0].api-key=${A_VARIABLE_THAT_IS_NOT_SET_ANYWHERE}")
                .run(context -> assertNotNull(context.getStartupFailure(),
                        "the key would have been the placeholder text"));
    }

    @Test
    void aVariableThatIsSetGivesTheKey() {
        new ApplicationContextRunner().withUserConfiguration(Wiring.class)
                .withSystemProperties("A_FAKE_KEY_FOR_THE_TEST=fake-key-of-the-test")
                .withPropertyValues("security.clients[0].name=linshare",
                        "security.clients[0].api-key=${A_FAKE_KEY_FOR_THE_TEST}")
                .run(context -> assertEquals(Optional.of("linshare"),
                        context.getBean(ClientRegistry.class).authenticate("fake-key-of-the-test")));
    }

    @Test
    void anUnknownClientHasTheDefaultPolicy() {
        assertEquals(Decision.review, registry("").policyOf("unknown").forLevel(Level.MEDIUM));
    }

    @Test
    void theKeysNeverAppearInTheTextOfTheConfiguration() {
        final String text = new ClientsProperties(List.of(client("linshare", "super-secret-key"))).toString();

        assertFalse(text.contains("super-secret-key"), text);
        assertTrue(text.contains("linshare"));
    }
}
