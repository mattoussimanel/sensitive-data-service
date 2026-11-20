package com.linagora.sensitivedata.domain;

/**
 * Why a file was not analysed. The name is a stable code for the callers ({@code reason_code}); the text is
 * the human reason that the answer has always carried ({@code reason}), unchanged. Neither ever contains
 * document content.
 */
public enum ReasonCode {

    EMPTY_FILE("empty file"),
    FILE_TOO_LARGE("file too large"),
    UNSUPPORTED_FORMAT("unsupported format"),
    CORRUPTED_FILE("corrupted file"),
    PASSWORD_PROTECTED("password protected"),
    NO_READABLE_TEXT("no readable text"),
    DECOMPRESSED_SIZE_EXCEEDED("decompressed size exceeds limit"),
    NO_DETECTOR_AVAILABLE("no requested detector available"),
    UPLOAD_UNREADABLE("could not read the uploaded file"),
    INTERNAL_ERROR("internal error");

    private final String text;

    ReasonCode(final String text) {
        this.text = text;
    }

    /** The human reason, as returned in {@code reason}. */
    public String text() {
        return text;
    }
}
