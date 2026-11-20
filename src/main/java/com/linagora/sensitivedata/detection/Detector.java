package com.linagora.sensitivedata.detection;

import java.util.List;

import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.Match;

/**
 * A detection engine that finds positions in the text: the rules and the NER implement this interface so they
 * can be added without changing the code that calls them. The LLM does not: it gives one level and categories,
 * no position, so {@code LlmDetector} is a separate class that {@code AnalysisService} calls on its own.
 */
public interface Detector {

    DetectorName name();

    /**
     * Throws {@link DetectorUnavailableException} when a remote service fails or times out.
     */
    List<Match> detect(DocumentText text);

    /** False when the detector cannot run at all (for example its service address is not set). */
    default boolean isAvailable() {
        return true;
    }
}
