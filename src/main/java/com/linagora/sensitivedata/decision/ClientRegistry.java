package com.linagora.sensitivedata.decision;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.config.ClientsProperties;
import com.linagora.sensitivedata.config.SecurityProperties;

/**
 * Who is calling, and which policy applies. A client is known by its API key (header {@code X-API-Key}).
 *
 * <p>The old single key ({@code API_KEY}) is the client {@code default}. Without any key the service is open and every
 * caller is {@code default}. The keys are compared in constant time, all of them, so that the time does not tell which
 * one was close. A client without a key can never be authenticated: a variable that is not set must not open a door.
 */
@Component
public final class ClientRegistry {

    /** The name of the client of an open service, and of the single legacy key. */
    public static final String DEFAULT = "default";

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]{1,40}");

    private final Map<String, ClientPolicy> policies = new LinkedHashMap<>();
    private final List<Entry> keys = new ArrayList<>();

    private record Entry(String name, byte[] key) {
    }

    public ClientRegistry(final SecurityProperties security, final ClientsProperties clients) {
        policies.put(DEFAULT, ClientPolicy.defaults());
        final Set<String> seenKeys = new HashSet<>();
        if (security.isApiKeyRequired()) {
            refuseAVariableThatIsNotSet(DEFAULT, security.apiKey());
            seenKeys.add(security.apiKey());
            keys.add(new Entry(DEFAULT, security.apiKey().getBytes(StandardCharsets.UTF_8)));
        }
        for (final ClientsProperties.Client client : clients.clients()) {
            if (!NAME.matcher(client.name()).matches()) {
                throw new IllegalStateException("A client needs a short name (letters, digits, . _ -)");
            }
            if (DEFAULT.equals(client.name()) || policies.containsKey(client.name())) {
                throw new IllegalStateException("Client name used twice or reserved: " + client.name());
            }
            policies.put(client.name(), client.policy());
            // A client without a usable key is a mistake (variable set but empty, ${X:} with an empty default, key not
            // written): refuse the start instead of leaving a client that silently cannot log in.
            if (client.apiKey() == null || client.apiKey().isBlank()) {
                throw new IllegalStateException("The API key of the client " + client.name()
                        + " is empty: export its variable before starting the service");
            }
            refuseAVariableThatIsNotSet(client.name(), client.apiKey());
            if (!seenKeys.add(client.apiKey())) {
                // Only the names of the clients are named: never a key.
                throw new IllegalStateException("The same API key is given to two clients (one is " + client.name() + ")");
            }
            keys.add(new Entry(client.name(), client.apiKey().getBytes(StandardCharsets.UTF_8)));
        }
    }

    /**
     * Spring leaves a placeholder that has no value as it is: with {@code api-key: ${CLIENT_X_KEY}} and the variable
     * not exported, the key would be the text "${CLIENT_X_KEY}", which anybody could send. A key that looks like a
     * variable is therefore refused. The message names the client, never the key.
     */
    private static void refuseAVariableThatIsNotSet(final String client, final String key) {
        if (key.startsWith("${") && key.contains("}")) {
            throw new IllegalStateException("The API key of the client " + client
                    + " is a variable that is not set: export it before starting the service");
        }
    }

    /** True when at least one key is configured: the document routes then need one. */
    public boolean isEnforced() {
        return !keys.isEmpty();
    }

    /** The name of the client that owns this key, or nothing. */
    public Optional<String> authenticate(final String provided) {
        if (provided == null || provided.isEmpty()) {
            return Optional.empty();
        }
        final byte[] bytes = provided.getBytes(StandardCharsets.UTF_8);
        String found = null;
        for (final Entry entry : keys) {
            // No early exit: every key is compared.
            if (MessageDigest.isEqual(entry.key(), bytes)) {
                found = entry.name();
            }
        }
        return Optional.ofNullable(found);
    }

    /** The policy of a client; the default policy for a name that is not known. */
    public ClientPolicy policyOf(final String name) {
        return policies.getOrDefault(name == null ? DEFAULT : name, policies.get(DEFAULT));
    }
}
