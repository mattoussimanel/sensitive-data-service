package com.linagora.sensitivedata.detection.llm;

/**
 * The LLM could not give a usable answer. The message is always a fixed reason chosen by the
 * code, never text from the document or from the model, so it is safe to log.
 */
public class LlmUnavailableException extends Exception {

    private static final long serialVersionUID = 1L;

    public LlmUnavailableException(final String reason) {
        super(reason);
    }
}
