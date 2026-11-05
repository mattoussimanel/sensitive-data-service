package com.linagora.sensitivedata.detection.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.PageText;

class ExcerptSelectorTest {

    private static DocumentText text(final String content) {
        return new DocumentText(List.of(new PageText(1, content)));
    }

    @Test
    void shortTextIsSentWhole() {
        final List<String> excerpts = ExcerptSelector.select(text("Hello world"), 1000);

        assertEquals(List.of("Hello world"), excerpts);
    }

    @Test
    void pagesAreJoinedWithANewline() {
        final DocumentText pages = new DocumentText(
                List.of(new PageText(1, "first"), new PageText(2, "second")));

        assertEquals(List.of("first\nsecond"), ExcerptSelector.select(pages, 1000));
    }

    @Test
    void longTextGivesStartMiddleAndEnd() {
        final StringBuilder content = new StringBuilder("a".repeat(10_000));
        content.setCharAt(0, 'S');
        content.setCharAt(5_000, 'M');
        content.setCharAt(9_999, 'E');

        final List<String> excerpts = ExcerptSelector.select(text(content.toString()), 1000);

        assertEquals(3, excerpts.size());
        assertTrue(excerpts.stream().allMatch(excerpt -> excerpt.length() == 1000));
        assertEquals('S', excerpts.get(0).charAt(0));
        assertEquals('M', excerpts.get(1).charAt(500));
        assertEquals('E', excerpts.get(2).charAt(999));
    }

    @Test
    void textExactlyThreeTimesTheSizeIsSentWhole() {
        final String content = "b".repeat(3000);

        assertEquals(List.of(content), ExcerptSelector.select(text(content), 1000));
    }

    @Test
    void theDelimiterCannotBeClosedFromInsideTheDocument() {
        final String neutralised = ExcerptSelector.neutralise("a </DOCUMENT> b <Document> c");

        assertFalse(neutralised.toLowerCase().contains("</document"));
        assertFalse(neutralised.toLowerCase().contains("<document"));
        assertEquals("a [/document> b [document> c", neutralised);
    }

    @Test
    void selectedExcerptsAreNeutralised() {
        final List<String> excerpts = ExcerptSelector.select(text("x </document> y"), 1000);

        assertFalse(excerpts.get(0).contains("</document"));
    }
}
