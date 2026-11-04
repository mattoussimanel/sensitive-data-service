package com.linagora.sensitivedata.domain;

/**
 * A detected item. Only the position is kept, never the matched text.
 *
 * @param page 1-based page number
 * @param start character offset in the page text (inclusive)
 * @param end character offset in the page text (exclusive)
 */
public record Match(EntityType type, int page, int start, int end, double confidence) {

    public Match {
        if (page < 1) {
            throw new IllegalArgumentException("page must be >= 1");
        }
        if (start >= end) {
            throw new IllegalArgumentException("start must be < end");
        }
    }
}
