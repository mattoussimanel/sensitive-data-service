package com.linagora.sensitivedata.domain;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class MatchTest {

    @Test
    void rejectsEmptyRange() {
        assertThrows(IllegalArgumentException.class,
                () -> new Match(EntityType.IBAN, 1, 5, 5, 1.0));
    }
}
