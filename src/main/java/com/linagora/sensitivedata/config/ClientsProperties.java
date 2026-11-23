package com.linagora.sensitivedata.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import com.linagora.sensitivedata.decision.ClientPolicy;

/**
 * The clients of the service (prefix {@code security.clients}): a name, an API key and a policy each. The key comes from
 * the environment or from a file that is not in the repository (see {@code clients.example.yml}) and is never printed.
 */
@ConfigurationProperties(prefix = "security")
public record ClientsProperties(@DefaultValue List<Client> clients) {

    public ClientsProperties {
        clients = clients == null ? List.of() : List.copyOf(clients);
    }

    /** One client: {@code policy} may be missing, then the default policy applies. */
    public record Client(String name, String apiKey, ClientPolicy policy) {

        public Client {
            name = name == null ? "" : name.trim();
            apiKey = apiKey == null ? "" : apiKey.trim();
            policy = policy == null ? ClientPolicy.defaults() : policy;
        }

        public boolean hasKey() {
            return !apiKey.isBlank();
        }

        /** Without the key: this object must be safe to print or log. */
        @Override
        public String toString() {
            return "Client[name=" + name + ", apiKey=" + (hasKey() ? "<hidden>" : "<none>") + "]";
        }
    }
}
