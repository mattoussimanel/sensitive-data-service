package com.linagora.sensitivedata.detection.llm;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.PageText;

/**
 * Chooses what the LLM reads: the whole text when it is short, otherwise three excerpts (start,
 * middle, end) of a bounded size. The LLM never receives more than three times that size.
 */
final class ExcerptSelector {

    private static final int EXCERPT_COUNT = 3;

    /** The data block sent to the LLM is delimited by these tags (case-insensitive). */
    private static final Pattern DELIMITER = Pattern.compile("<(/?)document", Pattern.CASE_INSENSITIVE);

    private ExcerptSelector() {
    }

    static List<String> select(final DocumentText text, final int excerptChars) {
        final String all = text.pages().stream().map(PageText::text).collect(Collectors.joining("\n"));
        if (all.length() <= (long) EXCERPT_COUNT * excerptChars) {
            return List.of(neutralise(all));
        }
        final int middleStart = (all.length() - excerptChars) / 2;
        return List.of(
                neutralise(all.substring(0, excerptChars)),
                neutralise(all.substring(middleStart, middleStart + excerptChars)),
                neutralise(all.substring(all.length() - excerptChars)));
    }

    /**
     * Breaks the opening and closing delimiter so a document cannot close the data block and have
     * its own sentences read as instructions. The length of the text does not change.
     */
    static String neutralise(final String excerpt) {
        return DELIMITER.matcher(excerpt).replaceAll("[$1document");
    }
}
