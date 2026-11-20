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
            "date de naissance: 3 décembre 1999|3 décembre 1999",
            // D8, specification 2: English documents.
            "Date of birth: 14 March 1984|14 March 1984",
            "Date of Birth 14th March 1984|14th March 1984",
            "He was born on March 14, 1984 in Leeds|March 14, 1984",
            "Born on 3 July 1990.|3 July 1990",
            "Birth date: 14 Mar 1984|14 Mar 1984",
            "DOB: 14/03/1984|14/03/1984",
            "DOB: 03/14/1985|03/14/1985",
            "Birthdate: 1 Sept. 1975|1 Sept. 1975",
            "Born 12-03-1980|12-03-1980"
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
            "Date de naissance : inconnue",
            "Invoice date: 14 March 1984",
            "Released on 3 July 1990",
            "Meeting on March 14, 2027",
            "Born in 1984",
            "Date of birth: unknown",
            "DOB: 32/13/1991",
            "DOB: 13/14/1991",
            "Reborn on 3 July 1990",
            "He was born to be wild, 14 March 1984 was the day"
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
        assertTimeoutPreemptively(Duration.ofSeconds(2),
                () -> find("Date of birth" + " ".repeat(200_000) + "x"));
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> find("Born on " + "1 ".repeat(100_000) + "x"));
    }

    @Test
    void severalBirthDatesAreAllFound() {
        assertEquals(2, find("Nee le 02/09/1991. Son fils, ne le 14/03/2020.").size());
    }
}
