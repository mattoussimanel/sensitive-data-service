package com.linagora.sensitivedata.domain;

import java.util.List;

/**
 * The text of a document, page by page, and the page areas the extractor already knows are
 * sensitive (for now the signed signature fields of a PDF). Only a PDF has areas.
 */
public record DocumentText(List<PageText> pages, List<AreaMatch> areas) {

    public DocumentText(final List<PageText> pages) {
        this(pages, List.of());
    }

    public int totalChars() {
        return pages.stream().mapToInt(page -> page.text().length()).sum();
    }
}
