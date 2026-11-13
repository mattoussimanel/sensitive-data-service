package com.linagora.sensitivedata.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;

class EntityTypeTest {

    @Test
    void ibanBelongsToFinancial() {
        assertEquals(Category.FINANCIAL, EntityType.IBAN.category());
    }

    @Test
    void phoneBelongsToContact() {
        assertEquals(Category.CONTACT, EntityType.PHONE.category());
    }

    @Test
    void everyTypeHasACategory() {
        for (final EntityType type : EntityType.values()) {
            assertNotNull(type.category(), type.name());
        }
        assertEquals(14, EntityType.values().length);
    }
}
