package com.linagora.sensitivedata.detection.rules;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.detection.Detector;
import com.linagora.sensitivedata.detection.DetectorUnavailableException;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

/**
 * Runs every rule and keeps one match per real item: a match fully contained in a longer match
 * of the same or higher precedence is dropped (the digits of an IBAN are not also a card number).
 */
@Component
public class RulesDetector implements Detector {

    /**
     * Precedence when two matches overlap. It follows the starting weights of the design, but is
     * deliberately separate from the scoring configuration: tuning a weight must not change which
     * of two overlapping matches is the real one.
     */
    private static final Map<EntityType, Integer> PRECEDENCE = new EnumMap<>(EntityType.class);

    static {
        PRECEDENCE.put(EntityType.FR_NIR, 45);
        PRECEDENCE.put(EntityType.ID_NUMBER, 40);
        PRECEDENCE.put(EntityType.HEALTH, 40);
        PRECEDENCE.put(EntityType.IBAN, 35);
        PRECEDENCE.put(EntityType.CREDIT_CARD, 35);
        PRECEDENCE.put(EntityType.BIRTH_DATE, 20);
        PRECEDENCE.put(EntityType.SALARY, 20);
        PRECEDENCE.put(EntityType.LICENSE_PLATE, 15);
        PRECEDENCE.put(EntityType.IP_ADDRESS, 10);
        // Equal to EMAIL: an e-mail address written as a login is the e-mail, not an online identifier.
        PRECEDENCE.put(EntityType.ONLINE_ID, 5);
        PRECEDENCE.put(EntityType.PERSON, 8);
        PRECEDENCE.put(EntityType.ADDRESS, 8);
        PRECEDENCE.put(EntityType.PHONE, 5);
        PRECEDENCE.put(EntityType.EMAIL, 5);
        PRECEDENCE.put(EntityType.SIRET, 3);
        PRECEDENCE.put(EntityType.SIREN, 3);
    }

    /** About how much text is scanned before the deadline is looked at again: roughly a second of work. */
    static final int WINDOW_CHARS = 500_000;

    /** How far past its end a window is scanned, so that an item written across the cut is found whole. */
    static final int OVERLAP_CHARS = 300;

    private final List<Rule> rules;

    public RulesDetector(final List<Rule> rules) {
        this.rules = List.copyOf(rules);
    }

    @Override
    public DetectorName name() {
        return DetectorName.rules;
    }

    @Override
    public List<Match> detect(final DocumentText text) {
        return detect(text, new ArrayList<>());
    }

    /**
     * A long page is scanned window by window (about {@value #WINDOW_CHARS} characters, cut at a line or a space).
     * The matches of each window are handed over in {@code found} as soon as it is done, and between two windows
     * the thread checks that it was not interrupted: when the time budget of the document passes, the work stops
     * (a regular expression cannot be interrupted in the middle of a scan) and what was found is kept.
     * A window is scanned a little beyond its end ({@value #OVERLAP_CHARS} characters) so that an item written
     * across the cut, an IBAN in groups of four, is found whole; the next window ignores what that item covers.
     */
    @Override
    public List<Match> detect(final DocumentText text, final Collection<Match> found) {
        final List<Match> result = new ArrayList<>();
        for (final PageText page : text.pages()) {
            final String content = page.text();
            int from = 0;
            int carriedUntil = 0; // an item of the previous window that runs past its end covers this far
            do {
                if (Thread.currentThread().isInterrupted()) {
                    throw DetectorUnavailableException.timeout();
                }
                final int to = windowEnd(content, from);
                final boolean last = to >= content.length();
                final PageText window = from == 0 && last ? page
                        : new PageText(page.number(), content.substring(from, Math.min(content.length(),
                                to + OVERLAP_CHARS)));
                final List<Match> candidates = new ArrayList<>();
                for (final Rule rule : rules) {
                    candidates.addAll(rule.find(window));
                }
                final List<Match> kept = new ArrayList<>();
                int farthestEnd = 0;
                for (final Match match : withoutSwallowed(candidates)) {
                    final int start = from + match.start();
                    if ((last || start < to) && start >= carriedUntil) {
                        kept.add(new Match(match.type(), match.page(), start, from + match.end(),
                                match.confidence()));
                        farthestEnd = Math.max(farthestEnd, from + match.end());
                    }
                }
                result.addAll(kept);
                found.addAll(kept);
                carriedUntil = farthestEnd > to ? farthestEnd : 0;
                from = to;
            } while (from < content.length());
        }
        result.sort(Comparator.comparingInt(Match::page).thenComparingInt(Match::start));
        return result;
    }

    /** The end of the window that starts at {@code from}: after the last line break, else space, near its limit. */
    private static int windowEnd(final String content, final int from) {
        final int limit = Math.min(content.length(), from + WINDOW_CHARS);
        if (limit == content.length()) {
            return limit;
        }
        final int floor = Math.max(from, limit - WINDOW_CHARS / 10);
        for (int i = limit - 1; i >= floor; i--) {
            if (content.charAt(i) == '\n') {
                return i + 1;
            }
        }
        for (int i = limit - 1; i >= floor; i--) {
            if (Character.isWhitespace(content.charAt(i))) {
                return i + 1;
            }
        }
        return limit;
    }

    /**
     * Sweeps the candidates by position (earliest start first, longest first) and compares each
     * one only with the matches still open at its start, so a text with tens of thousands of
     * findings is not compared pair by pair.
     */
    private static List<Match> withoutSwallowed(final List<Match> candidates) {
        final List<Match> sorted = new ArrayList<>(candidates);
        sorted.sort(Comparator.comparingInt(Match::start)
                .thenComparing(Comparator.comparingInt((Match m) -> m.end() - m.start()).reversed()));
        final List<Match> open = new ArrayList<>();
        final List<Match> kept = new ArrayList<>();
        for (final Match candidate : sorted) {
            open.removeIf(other -> other.end() <= candidate.start());
            if (open.stream().noneMatch(other -> swallows(other, candidate))) {
                kept.add(candidate);
            }
            open.add(candidate);
        }
        return kept;
    }

    private static boolean swallows(final Match outer, final Match inner) {
        if (outer == inner) {
            return false;
        }
        final boolean contains = outer.start() <= inner.start() && inner.end() <= outer.end();
        final boolean longer = (outer.end() - outer.start()) > (inner.end() - inner.start());
        return contains && longer && PRECEDENCE.get(outer.type()) >= PRECEDENCE.get(inner.type());
    }
}
