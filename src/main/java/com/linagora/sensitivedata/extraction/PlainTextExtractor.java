package com.linagora.sensitivedata.extraction;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.PageText;

@Component
public class PlainTextExtractor implements TextExtractor {

    @Override
    public boolean supports(final String filename) {
        return filename != null && filename.toLowerCase(Locale.ROOT).endsWith(".txt");
    }

    @Override
    public DocumentText extract(final byte[] content) {
        return new DocumentText(List.of(new PageText(1, new String(content, StandardCharsets.UTF_8))));
    }
}
