package com.linagora.sensitivedata.detection.llm;

/**
 * The LLM could not give a usable answer. The message is always a fixed reason chosen by the
 * code, never text from the document or from the model, so it is safe to log.
 */
public class LlmUnavailableException extends Exception {

    private static final long serialVersionUID = 1L;

    private final boolean timeout;

    public LlmUnavailableException(final String reason) {
        this(reason, false);
    }

    private LlmUnavailableException(final String reason, final boolean timeout) {
        super(reason);
        this.timeout = timeout;
    }

    /** The gateway did not answer in time (reported as {@code timeout}, not {@code unavailable}). */
    public static LlmUnavailableException timeout() {
        return new LlmUnavailableException("timeout", true);
    }

    public boolean isTimeout() {
        return timeout;
    }
}
