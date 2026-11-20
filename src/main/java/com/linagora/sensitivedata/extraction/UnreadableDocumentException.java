package com.linagora.sensitivedata.extraction;

import com.linagora.sensitivedata.domain.ReasonCode;

/**
 * The document cannot be read. The reason is one of the fixed codes returned to the client
 * ({@link ReasonCode#NO_READABLE_TEXT}, {@link ReasonCode#PASSWORD_PROTECTED},
 * {@link ReasonCode#CORRUPTED_FILE}, {@link ReasonCode#DECOMPRESSED_SIZE_EXCEEDED}). The message is its text:
 * it never contains document content.
 */
public class UnreadableDocumentException extends Exception {

    private static final long serialVersionUID = 1L;

    private final ReasonCode code;

    public UnreadableDocumentException(final ReasonCode code) {
        super(code.text());
        this.code = code;
    }

    public ReasonCode code() {
        return code;
    }
}
