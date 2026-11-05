package com.linagora.sensitivedata.analysis;

import java.util.EnumSet;
import java.util.Set;

import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.DetectorName;

/**
 * What the caller asked for. An empty {@code categories} set means all categories.
 */
public record AnalysisOptions(Set<DetectorName> detectors, Set<Category> categories,
        boolean includeLocations) {

    public AnalysisOptions {
        detectors = detectors == null || detectors.isEmpty() ? EnumSet.allOf(DetectorName.class)
                : Set.copyOf(detectors);
        categories = categories == null ? Set.of() : Set.copyOf(categories);
    }

    public static AnalysisOptions defaults() {
        return new AnalysisOptions(null, null, true);
    }
}
