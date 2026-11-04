package com.linagora.sensitivedata.detection.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

class SiretRuleTest {

    @Test
    void findsValidSiret() {
        final String text = "SIRET 356 000 000 00048 ok";
        final int start = text.indexOf("356");

        final List<Match> matches = new SiretRule().find(new PageText(1, text));

        assertEquals(1, matches.size());
        assertEquals(EntityType.SIRET, matches.get(0).type());
        assertEquals(start, matches.get(0).start());
        assertEquals(start + "356 000 000 00048".length(), matches.get(0).end());
    }

    @Test
    void invalidSiretIsIgnored() {
        assertTrue(new SiretRule().find(new PageText(1, "SIRET 356 000 000 00049")).isEmpty());
    }
}
