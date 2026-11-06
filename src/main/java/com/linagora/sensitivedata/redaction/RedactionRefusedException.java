package com.linagora.sensitivedata.redaction;

/**
 * The document cannot be redacted safely. The message is always a fixed reason chosen by the
 * code, never text from the document, so it can be returned and logged.
 */
public class RedactionRefusedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public RedactionRefusedException(final String reason) {
        super(reason);
    }
}
