package com.linagora.sensitivedata.config;

import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Scoring configuration (prefix {@code scoring}). The weights per entity type are
 * defined in application.yml so they can be tuned without touching the code.
 */
@ConfigurationProperties(prefix = "scoring")
public record ScoringProperties(
        Map<String, Integer> weights,
        @DefaultValue("30") int mediumFrom,
        @DefaultValue("70") int highFrom,
        @DefaultValue("0.10") double repeatBonus,
        @DefaultValue("10") int repeatCap) {
}
