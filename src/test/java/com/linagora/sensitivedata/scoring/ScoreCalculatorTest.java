package com.linagora.sensitivedata.scoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.linagora.sensitivedata.config.ScoringProperties;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Level;
import com.linagora.sensitivedata.domain.Match;

class ScoreCalculatorTest {

    private final ScoreCalculator calculator = new ScoreCalculator(new ScoringProperties(
            Map.of("FR_NIR", 45, "IBAN", 35, "EMAIL", 5), 30, 70, 0.10, 10));

    private static List<Match> matches(final EntityType type, final int count) {
        final List<Match> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(new Match(type, 1, i * 10, i * 10 + 5, 1.0));
        }
        return list;
    }

    private static List<Match> concat(final List<Match> first, final List<Match> second) {
        final List<Match> all = new ArrayList<>(first);
        all.addAll(second);
        return all;
    }

    @Test
    void noMatchesGivesZeroAndLow() {
        assertEquals(new ScoreResult(0, Level.LOW), calculator.compute(List.of(), Optional.empty()));
    }

    @Test
    void singleIbanGivesMedium() {
        assertEquals(new ScoreResult(35, Level.MEDIUM),
                calculator.compute(matches(EntityType.IBAN, 1), Optional.empty()));
    }

    @Test
    void nirPlusIbanGivesHigh() {
        final List<Match> all = concat(matches(EntityType.FR_NIR, 1), matches(EntityType.IBAN, 1));

        assertEquals(new ScoreResult(80, Level.HIGH), calculator.compute(all, Optional.empty()));
    }

    @Test
    void repeatedEmailsAddDiminishingPoints() {
        // round(5 x (1 + 0.10 x (3 - 1))) = round(6.0) = 6
        assertEquals(6, calculator.compute(matches(EntityType.EMAIL, 3), Optional.empty()).score());
    }

    @Test
    void repeatBonusStopsAtTenOccurrences() {
        final int ten = calculator.compute(matches(EntityType.EMAIL, 10), Optional.empty()).score();
        final int twoHundred = calculator.compute(matches(EntityType.EMAIL, 200), Optional.empty()).score();

        assertEquals(10, ten); // round(5 x 1.9) = round(9.5) = 10
        assertEquals(ten, twoHundred);
    }

    @Test
    void scoreIsCappedAt100() {
        final List<Match> all = concat(matches(EntityType.FR_NIR, 10), matches(EntityType.IBAN, 10));

        assertEquals(new ScoreResult(100, Level.HIGH), calculator.compute(all, Optional.empty()));
    }

    @Test
    void llmFloorHighRaisesLowToHigh() {
        final ScoreResult result = calculator.compute(List.of(), Optional.of(Level.HIGH));

        assertEquals(Level.HIGH, result.level());
        assertEquals(70, result.score());
    }

    @Test
    void llmFloorHighRaisesScoreOfAMediumDocument() {
        assertEquals(new ScoreResult(70, Level.HIGH),
                calculator.compute(matches(EntityType.IBAN, 1), Optional.of(Level.HIGH)));
    }

    @Test
    void llmFloorLowNeverLowersALevel() {
        assertEquals(new ScoreResult(35, Level.MEDIUM),
                calculator.compute(matches(EntityType.IBAN, 1), Optional.of(Level.LOW)));
    }

    @Test
    void llmFloorMediumNeverLowersHigh() {
        final List<Match> all = concat(matches(EntityType.FR_NIR, 1), matches(EntityType.IBAN, 1));

        assertEquals(new ScoreResult(80, Level.HIGH), calculator.compute(all, Optional.of(Level.MEDIUM)));
    }
}
