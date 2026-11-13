package com.linagora.sensitivedata.detection.rules;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.detection.Detector;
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
        final List<Match> result = new ArrayList<>();
        for (final PageText page : text.pages()) {
            final List<Match> candidates = new ArrayList<>();
            for (final Rule rule : rules) {
                candidates.addAll(rule.find(page));
            }
            result.addAll(withoutSwallowed(candidates));
        }
        result.sort(Comparator.comparingInt(Match::page).thenComparingInt(Match::start));
        return result;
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
