package com.linagora.sensitivedata.domain;

/**
 * What the service recommends to do with an analysed document. The caller applies it: the service blocks nothing
 * itself.
 */
public enum Decision {
    /** The document can go through. */
    allow,
    /** The document can go through after redaction (the caller asks for it with /v1/redact). */
    redact,
    /** The document must not go through. */
    block,
    /** A person has to look at it. */
    review
}
