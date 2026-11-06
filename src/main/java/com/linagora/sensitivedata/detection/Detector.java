package com.linagora.sensitivedata.detection;

import java.util.List;

import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.Match;

/**
 * A detection engine. The rules, the NER and the LLM all implement this interface so they can be
 * added without changing the code that calls them.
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
