package com.linagora.sensitivedata.extraction;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.PageText;
import com.linagora.sensitivedata.domain.ReasonCode;

@Component
public class CsvExtractor implements TextExtractor {

    @Override
    public boolean supports(final String filename) {
        return filename != null && filename.toLowerCase(Locale.ROOT).endsWith(".csv");
    }

    @Override
    public DocumentText extract(final byte[] content) throws UnreadableDocumentException {
        final List<String> rows = new ArrayList<>();
        try (Reader reader = new InputStreamReader(new ByteArrayInputStream(content), StandardCharsets.UTF_8);
                CSVParser parser = CSVFormat.DEFAULT.parse(reader)) {
            for (final CSVRecord record : parser) {
                rows.add(String.join(" ", record));
            }
        } catch (IOException | UncheckedIOException | IllegalArgumentException e) {
            throw new UnreadableDocumentException(ReasonCode.CORRUPTED_FILE);
        }
        return new DocumentText(List.of(new PageText(1, String.join("\n", rows))));
    }
}
