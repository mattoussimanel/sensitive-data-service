package com.linagora.sensitivedata.domain;

/**
 * A detected item that is not text but an area of a page (a signature, for example). Like
 * {@link Match} it holds a position only, never the content.
 *
 * @param page 1-based page number
 * @param x left edge, in points from the top-left corner of the page
 * @param y top edge, in points from the top-left corner of the page
 * @param width width in points
 * @param height height in points
 */
public record AreaMatch(EntityType type, int page, float x, float y, float width, float height) {

    public AreaMatch {
        if (page < 1) {
            throw new IllegalArgumentException("page must be >= 1");
        }
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("the area must have a size");
        }
    }
}
