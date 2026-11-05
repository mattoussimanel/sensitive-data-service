package com.linagora.sensitivedata.extraction;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.linagora.sensitivedata.domain.DocumentText;

class CsvExtractorTest {

    @Test
    void joinsCellsWithSpaceAndRowsWithNewline() throws Exception {
        final DocumentText text = new CsvExtractor()
                .extract("a,b\nc,d".getBytes(StandardCharsets.UTF_8));

        assertEquals(1, text.pages().size());
        assertEquals("a b\nc d", text.pages().get(0).text());
    }
}
