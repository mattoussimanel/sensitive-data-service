package com.linagora.sensitivedata.extraction;

/**
 * Text helpers shared by the extractors and the analysis service.
 */
public final class Texts {

    private Texts() {
    }

    /**
     * True when the text has nothing readable: only spaces (including no-break spaces, which
     * {@link String#isBlank()} does not count), line breaks, tabs or invisible format characters.
     */
    public static boolean isBlank(final String text) {
        return text.codePoints().allMatch(codePoint -> Character.isWhitespace(codePoint)
                || Character.isSpaceChar(codePoint)
                || Character.getType(codePoint) == Character.FORMAT);
    }
}
