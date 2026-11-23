package com.linagora.sensitivedata.decision;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.Decision;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Level;

/**
 * What a client wants done with a document. {@code levels} says what to do at each level (a level that is not written
 * keeps the default: low allow, medium review, high block); {@code blockTypes} are types that block whatever the
 * level; {@code reviewCategories} are categories that ask for a person even when the level is low.
 */
public record ClientPolicy(Map<Level, Decision> levels, Set<EntityType> blockTypes,
        Set<Category> reviewCategories) {

    public ClientPolicy {
        final Map<Level, Decision> merged = new EnumMap<>(Level.class);
        merged.put(Level.LOW, Decision.allow);
        merged.put(Level.MEDIUM, Decision.review);
        merged.put(Level.HIGH, Decision.block);
        if (levels != null) {
            merged.putAll(levels);
        }
        levels = Map.copyOf(merged);
        blockTypes = blockTypes == null ? Set.of() : Set.copyOf(blockTypes);
        reviewCategories = reviewCategories == null ? Set.of() : Set.copyOf(reviewCategories);
    }

    public static ClientPolicy defaults() {
        return new ClientPolicy(null, null, null);
    }

    public Decision forLevel(final Level level) {
        return levels.get(level);
    }
}
