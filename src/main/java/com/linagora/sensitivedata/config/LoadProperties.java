package com.linagora.sensitivedata.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How much the service takes at the same time (prefix {@code load}). What does not fit is refused at once, instead of
 * slowing every request down and filling the memory (an upload stays in memory and the NER is the bottleneck, see the
 * README).
 * <ul>
 *   <li>{@code maxConcurrentRequests}: how many document requests are in progress at most; the next one gets a 503
 *       and a {@code Retry-After}. Zero or less means no limit. 4 is a starting value, not a measured one.</li>
 *   <li>{@code maxInflightMb}: how many megabytes of uploads are held in memory at once, all requests together.
 *       A request counts for its {@code Content-Length}. 0 (the default) means a sixth of the heap, because the
 *       memory needed was measured at about five times the uploads in flight; a negative value means no limit.</li>
 * </ul>
 */
@ConfigurationProperties(prefix = "load")
public record LoadProperties(@DefaultValue("4") int maxConcurrentRequests,
        @DefaultValue("10") int retryAfterSeconds,
        @DefaultValue("0") int maxInflightMb) {

    public boolean isLimited() {
        return maxConcurrentRequests > 0;
    }
}
