package com.linagora.sensitivedata.detection.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

class IbanRuleTest {

    private final IbanRule rule = new IbanRule();

    @Test
    void findsValidIbanWithSpaces() {
        final String text = "IBAN FR76 3000 6000 0112 3456 7890 189 ok";
        final int start = text.indexOf("FR76");

        final List<Match> matches = rule.find(new PageText(1, text));

        assertEquals(1, matches.size());
        assertEquals(EntityType.IBAN, matches.get(0).type());
        assertEquals(start, matches.get(0).start());
        assertEquals(start + 33, matches.get(0).end());
        assertEquals(1, matches.get(0).page());
        assertEquals(1.0, matches.get(0).confidence());
    }

    @Test
    void findsIbanWithoutSpaces() {
        assertEquals(1, rule.find(new PageText(1, "FR7630006000011234567890189")).size());
    }

    @Test
    void invalidChecksumIsIgnored() {
        assertTrue(rule.find(new PageText(1, "IBAN FR76 3000 6000 0112 3456 7890 188 ok")).isEmpty());
    }
}
