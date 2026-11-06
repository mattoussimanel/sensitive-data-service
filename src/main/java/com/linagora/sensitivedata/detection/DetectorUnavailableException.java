package com.linagora.sensitivedata.detection;

/**
 * A detector could not run to the end. The message is always a fixed reason chosen by the code,
 * never text from the document or from a remote service, so it is safe to log.
 */
public class DetectorUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final boolean timeout;

    public DetectorUnavailableException(final String reason) {
        this(reason, false);
    }

    private DetectorUnavailableException(final String reason, final boolean timeout) {
        super(reason);
        this.timeout = timeout;
    }

    /** The remote service did not answer in time (reported as {@code timeout}). */
    public static DetectorUnavailableException timeout() {
        return new DetectorUnavailableException("timeout", true);
    }

    public boolean isTimeout() {
        return timeout;
    }
}
