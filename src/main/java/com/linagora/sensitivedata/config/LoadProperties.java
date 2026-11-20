package com.linagora.sensitivedata.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How many document requests the service takes at the same time (prefix {@code load}). The next one is refused at
 * once with 503 and a {@code Retry-After}, instead of slowing every request down and filling the memory (an
 * upload stays in memory: up to {@code limits.max-file-mb} per file, and the NER is the bottleneck, see the
 * README). Zero or less means no limit.
 *
 * <p>4 is a starting value, not a measured one: it is tuned on the target machine.
 */
@ConfigurationProperties(prefix = "load")
public record LoadProperties(@DefaultValue("4") int maxConcurrentRequests,
        @DefaultValue("10") int retryAfterSeconds) {

    public boolean isLimited() {
        return maxConcurrentRequests > 0;
    }
}
