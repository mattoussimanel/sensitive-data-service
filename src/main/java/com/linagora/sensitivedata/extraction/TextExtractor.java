package com.linagora.sensitivedata.extraction;

import com.linagora.sensitivedata.domain.DocumentText;

public interface TextExtractor {

    boolean supports(String filename);

    DocumentText extract(byte[] content) throws UnreadableDocumentException;
}
