package com.linagora.sensitivedata.domain;

import java.util.List;

public record DocumentText(List<PageText> pages) {

    public int totalChars() {
        return pages.stream().mapToInt(page -> page.text().length()).sum();
    }
}
