package com.linagora.sensitivedata.detection.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

class CreditCardRuleTest {

    private final CreditCardRule rule = new CreditCardRule();

    @Test
    void findsVisaTestNumber() {
        final String text = "Card 4111 1111 1111 1111 expires soon";
        final int start = text.indexOf("4111");

        final List<Match> matches = rule.find(new PageText(1, text));

        assertEquals(1, matches.size());
        assertEquals(EntityType.CREDIT_CARD, matches.get(0).type());
        assertEquals(start, matches.get(0).start());
        assertEquals(start + 19, matches.get(0).end());
    }

    @Test
    void failsLuhn() {
        assertTrue(rule.find(new PageText(1, "Card 4111111111111112")).isEmpty());
    }
}
