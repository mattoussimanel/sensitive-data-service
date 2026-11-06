package com.linagora.sensitivedata.detection.llm;

import java.util.Set;

import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.Level;

/**
 * What the LLM said about a document, after validation. It has no position: it can only raise
 * the level, never decide what is redacted.
 */
public record LlmAssessment(Level level, Set<Category> categories, boolean personalDataIsSubject) {

    public LlmAssessment {
        categories = Set.copyOf(categories);
    }
}
