package com.linagora.sensitivedata.decision;

import java.util.List;
import java.util.Objects;

import com.linagora.sensitivedata.api.dto.FileResult;
import com.linagora.sensitivedata.api.dto.FindingDto;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.Decision;
import com.linagora.sensitivedata.domain.Level;

/**
 * Decides what to recommend for one result, from the policy of the client. A pure function: no state, no request.
 *
 * <p>The order of the rules is the order of their strength:
 * <ol>
 *   <li>a blocked type was found: {@code block}, even if the analysis is not complete (what was found is enough);</li>
 *   <li>the analysis is not complete: {@code review}, never {@code allow} (specification 3.5);</li>
 *   <li>there is no level: {@code review};</li>
 *   <li>the table of the client for the level, but a review category found turns an {@code allow} into
 *       {@code review}.</li>
 * </ol>
 * A file that was not analysed has no decision (null), as it has no level.
 */
public final class DecisionEngine {

    private DecisionEngine() {
    }

    public static DecisionResult decide(final FileResult result, final ClientPolicy policy) {
        if (result.status() != FileResult.Status.analyzed) {
            return null;
        }
        final List<FindingDto> findings = result.findings() == null ? List.of() : result.findings();

        final List<String> blocked = findings.stream().map(FindingDto::type).filter(policy.blockTypes()::contains)
                .distinct().sorted().map(type -> "TYPE_" + type.name()).toList();
        if (!blocked.isEmpty()) {
            return new DecisionResult(Decision.block, blocked);
        }
        if (!Boolean.TRUE.equals(result.complete())) {
            return new DecisionResult(Decision.review, List.of("INCOMPLETE_ANALYSIS"));
        }
        final Level level = result.level();
        if (level == null) {
            return new DecisionResult(Decision.review, List.of("NO_LEVEL"));
        }
        final Decision byLevel = policy.forLevel(level);
        if (byLevel == Decision.allow) {
            final List<String> categories = findings.stream().map(FindingDto::category).filter(Objects::nonNull)
                    .filter(policy.reviewCategories()::contains).distinct().sorted()
                    .map((Category category) -> "CATEGORY_" + category.name()).toList();
            if (!categories.isEmpty()) {
                return new DecisionResult(Decision.review, categories);
            }
        }
        return new DecisionResult(byLevel, List.of("LEVEL_" + level.name()));
    }
}
