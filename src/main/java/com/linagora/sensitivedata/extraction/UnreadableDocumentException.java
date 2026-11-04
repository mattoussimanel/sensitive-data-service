package com.linagora.sensitivedata.extraction;

/**
 * The document cannot be read. The message is one of the fixed reasons returned to the client:
 * "no readable text", "password protected", "corrupted file",
 * "decompressed size exceeds limit". It never contains document content.
 */
public class UnreadableDocumentException extends Exception {

    private static final long serialVersionUID = 1L;

    public UnreadableDocumentException(final String reason) {
        super(reason);
    }
}
