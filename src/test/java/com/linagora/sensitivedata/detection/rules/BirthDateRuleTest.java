package com.linagora.sensitivedata.detection.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

class BirthDateRuleTest {

    private static List<Match> find(final String text) {
        return new BirthDateRule().find(new PageText(1, text));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Nee le 02/09/1991 a Nantes|02/09/1991",
            "Née le 2.9.1991|2.9.1991",
            "Il est né le 5 janvier 2002 a Lille|5 janvier 2002",
            "NE LE 1er MARS 1975|1er MARS 1975",
            "Date de naissance : 12-03-1980|12-03-1980",
            "date de naissance: 3 décembre 1999|3 décembre 1999"
    })
    void findsOnlyTheDateAfterABirthKeyword(final String text, final String date) {
        final List<Match> matches = find(text);

        assertEquals(1, matches.size());
        assertEquals(EntityType.BIRTH_DATE, matches.get(0).type());
        assertEquals(text.indexOf(date), matches.get(0).start());
        assertEquals(text.indexOf(date) + date.length(), matches.get(0).end());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Facture du 02/09/2026, payable avant le 30/09/2026",
            "Version 2.14.3 publiee le 04/11/2026",
            "Reunion le 3 mars 2027",
            "Nee le 32/13/1991",
            "ne le prochainement",
            "Date de naissance : inconnue"
    })
    void aDateWithoutABirthKeywordOrAnImpossibleDateIsNotBirthData(final String text) {
        assertTrue(find(text).isEmpty());
    }

    @Test
    void aHugeRunOfSpacesAfterTheKeywordIsScannedInLinearTime() {
        // Found by SonarQube: two stretches of spaces around an optional colon made the match quadratic.
        final String hostile = "Nee le" + " ".repeat(200_000) + "x";

        final List<Match> matches = assertTimeoutPreemptively(Duration.ofSeconds(2), () -> find(hostile));

        assertTrue(matches.isEmpty());
        assertTimeoutPreemptively(Duration.ofSeconds(2),
                () -> find("date de naissance" + " ".repeat(200_000) + "x"));
    }

    @Test
    void severalBirthDatesAreAllFound() {
        assertEquals(2, find("Nee le 02/09/1991. Son fils, ne le 14/03/2020.").size());
    }
}
