package com.linagora.sensitivedata.extraction;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;

@Component
public class ExtractorRegistry {

    private final List<TextExtractor> extractors;

    public ExtractorRegistry(final List<TextExtractor> extractors) {
        this.extractors = List.copyOf(extractors);
    }

    public Optional<TextExtractor> find(final String filename) {
        return extractors.stream().filter(extractor -> extractor.supports(filename)).findFirst();
    }
}
