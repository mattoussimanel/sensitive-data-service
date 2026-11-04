package com.linagora.sensitivedata.detection.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

class EmailRuleTest {

    @Test
    void findsAddress() {
        final String text = "write to contact@example.org.";
        final int start = text.indexOf("contact");

        final List<Match> matches = new EmailRule().find(new PageText(1, text));

        assertEquals(1, matches.size());
        assertEquals(EntityType.EMAIL, matches.get(0).type());
        assertEquals(start, matches.get(0).start());
        assertEquals(start + "contact@example.org".length(), matches.get(0).end());
    }
}
