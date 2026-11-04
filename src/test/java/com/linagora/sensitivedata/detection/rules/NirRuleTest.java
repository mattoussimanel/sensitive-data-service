package com.linagora.sensitivedata.detection.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

class NirRuleTest {

    private final NirRule rule = new NirRule();

    @Test
    void findsValidKey() {
        final String text = "NIR 2 85 05 75 123 456 23.";
        final int start = text.indexOf("2 85");

        final List<Match> matches = rule.find(new PageText(1, text));

        assertEquals(1, matches.size());
        assertEquals(EntityType.FR_NIR, matches.get(0).type());
        assertEquals(start, matches.get(0).start());
        assertEquals(start + "2 85 05 75 123 456 23".length(), matches.get(0).end());
    }

    @Test
    void findsContiguousNumber() {
        assertEquals(1, rule.find(new PageText(1, "285057512345623")).size());
    }

    @Test
    void rejectsWrongKey() {
        assertTrue(rule.find(new PageText(1, "NIR 2 85 05 75 123 456 24")).isEmpty());
    }

    @Test
    void acceptsCorsicaDepartment2A() {
        // 2A is replaced by 19 to compute the key.
        final long body = Long.parseLong("1850519123456");
        final String key = String.format("%02d", 97 - body % 97);

        final String text = "1 85 05 2A 123 456 " + key;

        assertEquals(1, rule.find(new PageText(1, text)).size());
    }

    @Test
    void acceptsCorsicaDepartment2B() {
        final long body = Long.parseLong("2850518123456");
        final String key = String.format("%02d", 97 - body % 97);

        assertEquals(1, rule.find(new PageText(1, "2 85 05 2B 123 456 " + key)).size());
    }
}
