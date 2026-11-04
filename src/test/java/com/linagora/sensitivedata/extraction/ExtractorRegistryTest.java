package com.linagora.sensitivedata.extraction;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.config.LimitsProperties;

class ExtractorRegistryTest {

    private final ExtractorRegistry registry = new ExtractorRegistry(List.of(
            new PlainTextExtractor(), new CsvExtractor(), new PdfExtractor(),
            new DocxExtractor(new LimitsProperties(50, 1_000_000, 60, 200))));

    @ParameterizedTest
    @ValueSource(strings = { "x.xlsx", "noextension", "", ".", "weird name é#%.", "x.txt.exe" })
    void unknownExtensionReturnsEmpty(final String filename) {
        assertTrue(registry.find(filename).isEmpty());
    }

    @Test
    void extensionIsCaseInsensitive() {
        assertInstanceOf(PdfExtractor.class, registry.find("Report.PDF").orElseThrow());
        assertInstanceOf(DocxExtractor.class, registry.find("a.DocX").orElseThrow());
        assertInstanceOf(CsvExtractor.class, registry.find("a.csv").orElseThrow());
        assertInstanceOf(PlainTextExtractor.class, registry.find("a.txt").orElseThrow());
    }
}
