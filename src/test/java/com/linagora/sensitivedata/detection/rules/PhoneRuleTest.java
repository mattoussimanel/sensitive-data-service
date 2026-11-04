package com.linagora.sensitivedata.detection.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

class PhoneRuleTest {

    private final PhoneRule rule = new PhoneRule();

    @ParameterizedTest
    @ValueSource(strings = { "06 12 34 56 78", "+33 6 12 34 56 78", "0612345678", "06.12.34.56.78" })
    void findsFrenchMobile(final String number) {
        final String text = "Call " + number + " now";
        final int start = text.indexOf(number);

        final List<Match> matches = rule.find(new PageText(1, text));

        assertEquals(1, matches.size());
        assertEquals(EntityType.PHONE, matches.get(0).type());
        assertEquals(start, matches.get(0).start());
        assertEquals(start + number.length(), matches.get(0).end());
    }

    @Test
    void tooManyDigitsIsNotAPhone() {
        assertTrue(rule.find(new PageText(1, "06 12 34 56 78 90")).isEmpty());
    }
}
