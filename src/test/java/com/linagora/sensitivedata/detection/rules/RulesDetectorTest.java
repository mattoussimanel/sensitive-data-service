package com.linagora.sensitivedata.detection.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.detection.DetectorUnavailableException;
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

    /** One page of 1.3 million characters, an e-mail address every 100,000: three windows of 500,000. */
    private static String longPageWithAnEmailEvery100000() {
        final StringBuilder text = new StringBuilder();
        while (text.length() < 1_300_000) {
            text.append("x".repeat(99_000)).append(" a").append(text.length()).append("@example.org\n");
        }
        return text.toString();
    }

    /** O7: a long page is scanned window by window, and the result is the same as one scan of the whole page. */
    @Test
    void aLongPageIsScannedByWindowsWithTheSameResultAsOneScan() {
        final String text = longPageWithAnEmailEvery100000();
        final List<Match> expected = new EmailRule().find(new PageText(1, text));

        final List<Match> matches = detector.detect(page(text));

        assertTrue(expected.size() >= 12, "the page holds a dozen e-mail addresses");
        assertEquals(expected, matches);
    }

    @Test
    void theWindowsAreCutAtWhitespaceSoNoItemIsCutInTwo() {
        // An IBAN written across the first window boundary must still be found, whole.
        final String filler = "x".repeat(RulesDetector.WINDOW_CHARS - 20);
        final String text = filler + " " + IBAN + " " + "y".repeat(100);

        final List<Match> matches = detector.detect(page(text));

        assertEquals(1, matches.size());
        assertEquals(EntityType.IBAN, matches.get(0).type());
        assertEquals(filler.length() + 1, matches.get(0).start());
        assertEquals(filler.length() + 1 + IBAN.length(), matches.get(0).end());
    }

    @Test
    void aPageWithoutAnyWhitespaceIsStillScanned() {
        assertTrue(detector.detect(page("x".repeat(1_300_000))).isEmpty());
    }

    /** Specification 5, "partial response flagged": what the finished windows found is handed over at once. */
    @Test
    void theMatchesOfEachWindowAreHandedOverBeforeTheNextOneIsScanned() {
        final List<Match> found = new ArrayList<>() {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean addAll(final java.util.Collection<? extends Match> matches) {
                final boolean changed = super.addAll(matches);
                Thread.currentThread().interrupt(); // the deadline passes after the first window
                return changed;
            }
        };

        try {
            assertThrows(DetectorUnavailableException.class,
                    () -> detector.detect(page(longPageWithAnEmailEvery100000()), found));
        } finally {
            Thread.interrupted(); // never leave the flag set for the other tests
        }

        assertFalse(found.isEmpty(), "the first window was handed over");
        assertTrue(found.size() < 13, "the last windows were not scanned: " + found.size());
        assertTrue(found.stream().allMatch(match -> match.start() < RulesDetector.WINDOW_CHARS),
                "only the first window");
    }

    /** The inputs a hostile or careless caller can send: one long run of the characters the rules look for. */
    static Stream<Arguments> hostileTexts() {
        final int n = 300_000;
        return Stream.of(
                Arguments.of("letters", "a".repeat(n)),
                Arguments.of("digits", "1".repeat(n)),
                Arguments.of("digits and spaces", "1 ".repeat(n / 2)),
                Arguments.of("a@ again and again", "a@".repeat(n / 2)),
                Arguments.of("a. again and again", "a.".repeat(n / 2)),
                Arguments.of("a domain without end", "a@" + "b.".repeat(n / 2)),
                Arguments.of("a local part without @", "x".repeat(n) + ".org"),
                Arguments.of("dashes", "-".repeat(n)),
                Arguments.of("spaces", " ".repeat(n)),
                Arguments.of("IBAN prefix", "FR76 ".repeat(n / 5)),
                Arguments.of("birth keywords", "Born on ".repeat(n / 8)),
                Arguments.of("label without value", "identifiant : ".repeat(n / 14)),
                Arguments.of("login is", "your login is ".repeat(n / 14)),
                Arguments.of("IP keyword", "ip ".repeat(n / 3)),
                Arguments.of("plate-like", "AB-123-".repeat(n / 7)));
    }

    /**
     * Found while measuring O7: an e-mail address rule that scanned a long run of letters again from each character
     * never ended on 500,000 characters, and a regular expression cannot be interrupted. Every rule must stay
     * linear on such input.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("hostileTexts")
    void everyRuleStaysFastOnAHostileText(final String name, final String text) {
        final RulesDetector all = new RulesDetector(List.of(new IbanRule(), new CreditCardRule(), new NirRule(),
                new SiretRule(), new SirenRule(), new PhoneRule(), new EmailRule(), new BirthDateRule(),
                new LicensePlateRule(), new IpAddressRule(), new OnlineIdRule()));

        assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () -> all.detect(page(text)), name);
    }

    @Test
    void anInterruptedDetectionStopsInsteadOfBurningTheProcessor() {
        Thread.currentThread().interrupt();
        try {
            assertThrows(DetectorUnavailableException.class,
                    () -> detector.detect(page(longPageWithAnEmailEvery100000())));
        } finally {
            Thread.interrupted();
        }
    }
}
