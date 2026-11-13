package com.linagora.sensitivedata.detection.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

class LicensePlateRuleTest {

    private final LicensePlateRule rule = new LicensePlateRule();

    @Test
    void findsCurrentPlateWithItsPosition() {
        final String text = "Vehicle AB-123-CD parked.";
        final int start = text.indexOf("AB-");

        final List<Match> matches = rule.find(new PageText(2, text));

        assertEquals(1, matches.size());
        assertEquals(EntityType.LICENSE_PLATE, matches.get(0).type());
        assertEquals(2, matches.get(0).page());
        assertEquals(start, matches.get(0).start());
        assertEquals(start + 9, matches.get(0).end());
    }

    @ParameterizedTest
    @ValueSource(strings = {"AB-123-CD", "AB 123 CD", "AB123CD", "AB 123 CD"})
    void findsTheUsualWritings(final String plate) {
        assertEquals(1, rule.find(new PageText(1, "plate " + plate + " end")).size());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "AI-123-CD", // I is never used
            "AB-123-CO", // O is never used
            "UB-123-CD", // U is never used
            "SS-123-CD", // series not issued
            "ab-123-cd", // plates are written in capitals
            "ABC-123-CD", // glued to a third letter
            "AB-1234-CD", // four digits
            "XAB-123-CD"})
    void ignoresWhatIsNotAPlate(final String text) {
        assertTrue(rule.find(new PageText(1, "ref " + text + " end")).isEmpty());
    }

    @Test
    void oldFormatIsFoundOnlyAfterAContextWord() {
        final String text = "Plaque d'immatriculation : 1234 AB 56";

        final List<Match> matches = rule.find(new PageText(1, text));

        assertEquals(1, matches.size());
        assertEquals(text.indexOf("1234"), matches.get(0).start());
        assertEquals(text.length(), matches.get(0).end());
        assertTrue(rule.find(new PageText(1, "Reference 1234 AB 56")).isEmpty());
    }

    @Test
    void oldFormatWithCorsicanDepartment() {
        assertEquals(1, rule.find(new PageText(1, "immatriculation 123 AB 2A")).size());
    }
}
