package com.linagora.sensitivedata.detection.ner;

import java.util.ArrayList;
import java.util.List;

/**
 * Cuts a page into overlapping chunks so no entity is lost at a boundary. A chunk ends right
 * after a whitespace when there is one in its last {@code overlap} characters; the next chunk
 * starts {@code overlap} characters before that end.
 */
final class NerChunker {

    record Chunk(int offset, String text) {
    }

    private NerChunker() {
    }

    static List<Chunk> chunks(final String text, final int size, final int overlap) {
        final List<Chunk> chunks = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + size);
            if (end < text.length()) {
                end = lastWhitespaceEnd(text, Math.max(start + 1, end - overlap), end);
            }
            chunks.add(new Chunk(start, text.substring(start, end)));
            if (end == text.length()) {
                break;
            }
            start = Math.max(start + 1, end - overlap);
        }
        return chunks;
    }

    /** Index just after the last whitespace in [from, end), or {@code end} if there is none. */
    private static int lastWhitespaceEnd(final String text, final int from, final int end) {
        for (int i = end - 1; i >= from; i--) {
            if (Character.isWhitespace(text.charAt(i))) {
                return i + 1;
            }
        }
        return end;
    }
}
