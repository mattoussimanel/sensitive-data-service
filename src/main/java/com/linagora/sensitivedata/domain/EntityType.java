package com.linagora.sensitivedata.domain;

/**
 * Entity types of the API contract, each belonging to one category.
 */
public enum EntityType {
    PERSON(Category.IDENTITY),
    ADDRESS(Category.CONTACT),
    BIRTH_DATE(Category.IDENTITY),
    SALARY(Category.HR),
    HEALTH(Category.HEALTH),
    ID_NUMBER(Category.IDENTITY),
    FR_NIR(Category.IDENTITY),
    IBAN(Category.FINANCIAL),
    CREDIT_CARD(Category.FINANCIAL),
    SIRET(Category.FINANCIAL),
    SIREN(Category.FINANCIAL),
    PHONE(Category.CONTACT),
    EMAIL(Category.CONTACT),
    LICENSE_PLATE(Category.IDENTITY),
    IP_ADDRESS(Category.IDENTITY),
    ONLINE_ID(Category.IDENTITY),
    // Special categories (GDPR art. 9), found by the NER only.
    TRADE_UNION(Category.HR),
    RELIGION(Category.IDENTITY),
    BIOMETRIC(Category.IDENTITY),
    // Found in the layout of a PDF (an area of a page), not in its text.
    SIGNATURE(Category.IDENTITY);

    private final Category category;

    EntityType(final Category category) {
        this.category = category;
    }

    public Category category() {
        return category;
    }
}
