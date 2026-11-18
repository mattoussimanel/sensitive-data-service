package com.linagora.sensitivedata.scoring;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.config.ScoringProperties;
import com.linagora.sensitivedata.domain.AreaMatch;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Level;
import com.linagora.sensitivedata.domain.Match;

/**
 * Turns the matches into a score from 0 to 100 and a level.
 *
 * <p>A type found {@code count} times scores
 * {@code weight x (1 + repeatBonus x (min(count, repeatCap) - 1))}. The total is rounded and
 * capped at 100. The LLM floor can only raise the level (and the score up to that level's
 * threshold), never lower it.
 */
@Component
public class ScoreCalculator {

    private static final int MAX_SCORE = 100;

    private final ScoringProperties properties;

    public ScoreCalculator(final ScoringProperties properties) {
        this.properties = properties;
    }

    public ScoreResult compute(final List<Match> matches, final Optional<Level> llmFloor) {
        return compute(matches, List.of(), llmFloor);
    }

    /** Text matches and page areas (a signature) count the same way: by type. */
    public ScoreResult compute(final List<Match> matches, final List<AreaMatch> areas,
            final Optional<Level> llmFloor) {
        final Map<EntityType, Integer> counts = new EnumMap<>(EntityType.class);
        for (final Match match : matches) {
            counts.merge(match.type(), 1, Integer::sum);
        }
        for (final AreaMatch area : areas) {
            counts.merge(area.type(), 1, Integer::sum);
        }

        double total = 0;
        for (final Map.Entry<EntityType, Integer> entry : counts.entrySet()) {
            final int weight = weightOf(entry.getKey());
            final int counted = Math.min(entry.getValue(), properties.repeatCap());
            total += weight * (1 + properties.repeatBonus() * (counted - 1));
        }
        int score = (int) Math.min(MAX_SCORE, Math.round(total));

        if (llmFloor.isPresent()) {
            score = Math.max(score, thresholdOf(llmFloor.get()));
        }
        return new ScoreResult(score, levelOf(score));
    }

    private int weightOf(final EntityType type) {
        final Map<String, Integer> weights = properties.weights();
        if (weights == null) {
            return 0;
        }
        return weights.getOrDefault(type.name(), 0);
    }

    private int thresholdOf(final Level level) {
        return switch (level) {
            case HIGH -> properties.highFrom();
            case MEDIUM -> properties.mediumFrom();
            case LOW -> 0;
        };
    }

    private Level levelOf(final int score) {
        if (score >= properties.highFrom()) {
            return Level.HIGH;
        }
        if (score >= properties.mediumFrom()) {
            return Level.MEDIUM;
        }
        return Level.LOW;
    }
}
