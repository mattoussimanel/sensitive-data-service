package com.linagora.sensitivedata.detection.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

class SirenRuleTest {

    @Test
    void findsValidSiren() {
        final String text = "SIREN 356 000 000.";
        final int start = text.indexOf("356");

        final List<Match> matches = new SirenRule().find(new PageText(1, text));

        assertEquals(1, matches.size());
        assertEquals(EntityType.SIREN, matches.get(0).type());
        assertEquals(start, matches.get(0).start());
        assertEquals(start + "356 000 000".length(), matches.get(0).end());
    }

    @Test
    void invalidSirenIsIgnored() {
        assertTrue(new SirenRule().find(new PageText(1, "SIREN 356 000 001")).isEmpty());
    }

    @Test
    void sirenInsideASiretIsNotReportedSeparately() {
        assertTrue(new SirenRule().find(new PageText(1, "SIRET 356 000 000 00048")).isEmpty());
    }
}
