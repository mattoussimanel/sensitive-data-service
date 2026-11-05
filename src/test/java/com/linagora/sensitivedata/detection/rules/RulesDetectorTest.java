package com.linagora.sensitivedata.detection.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.DocumentText;

class RulesDetectorTest {

    private static final String IBAN = "FR76 3000 6000 0112 3456 7890 189";

    private final RulesDetector detector = new RulesDetector(List.of(new IbanRule(),
            new CreditCardRule(), new NirRule(), new SiretRule(), new SirenRule(), new PhoneRule(),
            new EmailRule()));

    private static DocumentText page(final String text) {
        return new DocumentText(List.of(new PageText(1, text)));
    }

    private static Rule fixed(final EntityType type, final int start, final int end) {
        return new Rule() {
            @Override
            public EntityType type() {
                return type;
            }

            @Override
            public List<Match> find(final PageText page) {
                return List.of(new Match(type, page.number(), start, end, 1.0));
            }
        };
    }

    @Test
    void isNamedRules() {
        assertEquals(DetectorName.rules, detector.name());
    }

    @Test
    void ibanDigitsAreNotAlsoACard() {
        final List<Match> matches = detector.detect(page("IBAN " + IBAN + " ok"));

        assertEquals(1, matches.size());
        assertEquals(EntityType.IBAN, matches.get(0).type());
    }

    @Test
    void matchContainedInAHigherPriorityMatchIsRemoved() {
        final RulesDetector fake = new RulesDetector(
                List.of(fixed(EntityType.IBAN, 5, 38), fixed(EntityType.CREDIT_CARD, 10, 29)));

        final List<Match> matches = fake.detect(page("x".repeat(60)));

        assertEquals(1, matches.size());
        assertEquals(EntityType.IBAN, matches.get(0).type());
    }

    @Test
    void containedMatchOfHigherPriorityIsKept() {
        final RulesDetector fake = new RulesDetector(
                List.of(fixed(EntityType.EMAIL, 5, 38), fixed(EntityType.IBAN, 10, 29)));

        assertEquals(2, fake.detect(page("x".repeat(60))).size());
    }

    @Test
    void sameRangeOnDifferentPagesIsNotDeduplicated() {
        final RulesDetector fake = new RulesDetector(List.of(fixed(EntityType.IBAN, 0, 5)));

        final List<Match> matches = fake.detect(new DocumentText(
                List.of(new PageText(1, "x".repeat(10)), new PageText(2, "x".repeat(10)))));

        assertEquals(2, matches.size());
    }

    @Test
    void nonBreakingSpacesAreTolerated() {
        final String nbsp = IBAN.replace(' ', ' ');
        final String text = "IBAN " + nbsp + " ok";
        final int start = text.indexOf("FR76");

        final List<Match> matches = detector.detect(page(text));

        assertEquals(1, matches.size());
        assertEquals(EntityType.IBAN, matches.get(0).type());
        assertEquals(start, matches.get(0).start());
        assertEquals(start + IBAN.length(), matches.get(0).end());
    }

    @Test
    void dashesAreTolerated() {
        final String text = "IBAN " + IBAN.replace(' ', '-') + " ok";

        final List<Match> matches = detector.detect(page(text));

        assertEquals(1, matches.size());
        assertEquals(EntityType.IBAN, matches.get(0).type());
    }

    @Test
    void phoneInsideAnEmailIsNotReported() {
        final List<Match> matches = detector.detect(page("mail 0612345678@example.org"));

        assertEquals(1, matches.size());
        assertEquals(EntityType.EMAIL, matches.get(0).type());
    }

    @Test
    void findsSeveralTypesInOrderOfPosition() {
        final List<Match> matches = detector.detect(
                page("a@b.org then " + IBAN + " then NIR 2 85 05 75 123 456 23"));

        assertEquals(List.of(EntityType.EMAIL, EntityType.IBAN, EntityType.FR_NIR),
                matches.stream().map(Match::type).toList());
    }

    @Test
    void aMillionCharactersOfEmailsAreScannedInLinearTime() {
        final StringBuilder text = new StringBuilder();
        for (int i = 0; i < 45_000; i++) {
            text.append("user").append(i).append("@example.com\n");
        }

        final List<Match> matches = assertTimeoutPreemptively(java.time.Duration.ofSeconds(3),
                () -> detector.detect(page(text.toString())));

        assertEquals(45_000, matches.size());
    }
}
