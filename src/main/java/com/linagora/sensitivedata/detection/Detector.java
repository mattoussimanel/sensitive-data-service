package com.linagora.sensitivedata.detection;

import java.util.Collection;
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

    /**
     * Like {@link #detect(DocumentText)}, and puts every match into {@code found} as soon as it is known, so
     * that the caller keeps what was found if this call times out or fails (specification 5: a partial
     * response is flagged, never silence). {@code found} is safe for concurrent use; until the call returns it
     * may hold overlapping or repeated matches, see {@link #clean(List)}. The default gives everything at the
     * end, which is right for a detector that is fast or cannot report progress.
     */
    default List<Match> detect(final DocumentText text, final Collection<Match> found) {
        final List<Match> all = detect(text);
        found.addAll(all);
        return all;
    }

    /** Turns the matches handed over before the end into a list like a final result (for example merged). */
    default List<Match> clean(final List<Match> partial) {
        return partial;
    }

    /** False when the detector cannot run at all (for example its service address is not set). */
    default boolean isAvailable() {
        return true;
    }
}
