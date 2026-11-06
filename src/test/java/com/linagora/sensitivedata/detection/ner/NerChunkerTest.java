package com.linagora.sensitivedata.detection.ner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class NerChunkerTest {

    @Test
    void aShortTextIsOneChunk() {
        final List<NerChunker.Chunk> chunks = NerChunker.chunks("hello world", 4000, 200);

        assertEquals(1, chunks.size());
        assertEquals(0, chunks.get(0).offset());
        assertEquals("hello world", chunks.get(0).text());
    }

    @Test
    void aLongTextIsCoveredByOverlappingChunksCutAtWhitespace() {
        final String text = "word ".repeat(2000);

        final List<NerChunker.Chunk> chunks = NerChunker.chunks(text, 4000, 200);

        assertTrue(chunks.size() > 2);
        assertEquals(0, chunks.get(0).offset());
        for (int i = 0; i < chunks.size(); i++) {
            final NerChunker.Chunk chunk = chunks.get(i);
            assertTrue(chunk.text().length() <= 4000);
            assertEquals(chunk.text(), text.substring(chunk.offset(), chunk.offset() + chunk.text().length()));
            if (i < chunks.size() - 1) {
                final NerChunker.Chunk next = chunks.get(i + 1);
                assertTrue(next.offset() < chunk.offset() + chunk.text().length(), "chunks overlap");
                assertTrue(Character.isWhitespace(chunk.text().charAt(chunk.text().length() - 1)),
                        "a chunk ends after a whitespace, not inside a word");
            }
        }
        final NerChunker.Chunk last = chunks.get(chunks.size() - 1);
        assertEquals(text.length(), last.offset() + last.text().length());
    }

    @Test
    void aTextWithoutWhitespaceStillMakesProgress() {
        final String text = "x".repeat(10_000);

        final List<NerChunker.Chunk> chunks = NerChunker.chunks(text, 4000, 200);

        final NerChunker.Chunk last = chunks.get(chunks.size() - 1);
        assertEquals(text.length(), last.offset() + last.text().length());
        assertTrue(chunks.size() < 10);
    }

    @Test
    void anEmptyTextHasNoChunk() {
        assertTrue(NerChunker.chunks("", 4000, 200).isEmpty());
    }
}
