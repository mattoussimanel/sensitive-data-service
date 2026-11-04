package com.linagora.sensitivedata.extraction;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.linagora.sensitivedata.domain.DocumentText;

class PlainTextExtractorTest {

    @Test
    void keepsTextAsSinglePage() throws Exception {
        final DocumentText text = new PlainTextExtractor()
                .extract("Hello\nWorld".getBytes(StandardCharsets.UTF_8));

        assertEquals(1, text.pages().size());
        assertEquals(1, text.pages().get(0).number());
        assertEquals("Hello\nWorld", text.pages().get(0).text());
    }
}
