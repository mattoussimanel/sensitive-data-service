package com.linagora.sensitivedata.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configurable limits (prefix {@code limits}).
 */
@ConfigurationProperties(prefix = "limits")
public record LimitsProperties(
        @DefaultValue("50") int maxFileMb,
        @DefaultValue("1000000") int maxTextChars,
        @DefaultValue("60") int maxDocumentSeconds,
        @DefaultValue("200") int maxDecompressedMb) {
}
