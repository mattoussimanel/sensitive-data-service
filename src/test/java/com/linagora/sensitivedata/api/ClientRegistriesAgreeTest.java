package com.linagora.sensitivedata.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;
import com.linagora.sensitivedata.decision.ClientPolicy;
import com.linagora.sensitivedata.decision.ClientRegistry;
import com.linagora.sensitivedata.decision.DecisionEngine;

/**
 * There are two {@link ClientRegistry} in the application: the one the API key filter builds for itself, and the Spring
 * component the controllers receive. They are built from the same properties and never change, so they must agree.
 * This guards it: for every key we can think of, the filter must accept the key exactly when the registry of the
 * controllers knows it, and the decision given must be the one of the policy that registry gives to that client. If
 * the policies ever become reloadable, or one registry is built differently, this test fails before a client can be
 * accepted by one and refused (or given another policy) by the other.
 */
@SpringBootTest(properties = {
        "security.clients[0].name=linshare", "security.clients[0].api-key=key-linshare",
        "security.clients[1].name=twake", "security.clients[1].api-key=key-twake",
        "security.clients[1].policy.levels.MEDIUM=redact",
        "security.clients[2].name=strict", "security.clients[2].api-key=key-strict",
        "security.clients[2].policy.block-types[0]=IBAN",
        "security.clients[3].name=legacy.name_1", "security.clients[3].api-key=Key With Spaces/é" })
@AutoConfigureMockMvc
class ClientRegistriesAgreeTest {

    private static final String[] KEYS = { "key-linshare", "key-twake", "key-strict", "Key With Spaces/é",
            "KEY-LINSHARE", "key-linshar", "key-linsharee", "key-linshare ", " key-linshare", "key-twake\t", "nope",
            "", "   ", "default", "linshare", "${CLIENT_LINSHARE_KEY}", "key-linshare,key-twake" };

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ClientRegistry controllersRegistry;

    private MvcResult analyze(final String key) throws Exception {
        return mockMvc.perform(multipart("/v1/analyze")
                .file(new MockMultipartFile("files", "a.txt", "text/plain",
                        "Please pay to IBAN FR76 3000 6000 0112 3456 7890 189.\n".getBytes(StandardCharsets.UTF_8)))
                .param("detectors", "rules").header("X-API-Key", key)).andReturn();
    }

    @Test
    void theFilterAcceptsAKeyExactlyWhenTheRegistryOfTheControllersKnowsIt() throws Exception {
        for (final String key : KEYS) {
            final Optional<String> client = controllersRegistry.authenticate(key);
            final MvcResult result = analyze(key);

            assertEquals(client.isPresent() ? 200 : 401, result.getResponse().getStatus(),
                    "the two registries disagree on the key #" + java.util.Arrays.asList(KEYS).indexOf(key));
        }
    }

    @Test
    void theDecisionGivenIsTheOneOfThePolicyOfTheClientTheRegistryNames() throws Exception {
        for (final String key : KEYS) {
            final Optional<String> client = controllersRegistry.authenticate(key);
            if (client.isEmpty()) {
                continue;
            }
            final String body = analyze(key).getResponse().getContentAsString();
            final String decision = JsonPath.read(body, "$.results[0].decision");
            final ClientPolicy policy = controllersRegistry.policyOf(client.get());

            // MEDIUM level (an IBAN alone): the table of the client, or a block if the client blocks IBANs.
            final String expected = policy.blockTypes().stream().anyMatch(type -> type.name().equals("IBAN"))
                    ? "block"
                    : policy.forLevel(com.linagora.sensitivedata.domain.Level.MEDIUM).name();
            assertEquals(expected, decision, "client " + client.get());
        }
    }

    @Test
    void everyClientOfTheConfigurationHasItsOwnPolicyInTheRegistry() {
        assertNotNull(DecisionEngine.class);
        assertEquals(Optional.of("linshare"), controllersRegistry.authenticate("key-linshare"));
        assertEquals(Optional.of("twake"), controllersRegistry.authenticate("key-twake"));
        assertEquals(Optional.of("strict"), controllersRegistry.authenticate("key-strict"));
        assertEquals(Optional.of("legacy.name_1"), controllersRegistry.authenticate("Key With Spaces/é"));
    }
}
