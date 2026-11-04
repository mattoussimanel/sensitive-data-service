package com.linagora.sensitivedata.detection.rules;

import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.domain.EntityType;

@Component
public class SirenRule extends RegexRule {

    /** A separator followed by a digit means the number goes on (for example a SIRET). */
    private static final String NOT_FOLLOWED_BY_MORE_DIGITS = "(?![ \\u00A0\\u202F\\u2010-\\u2015-]\\d)";

    public SirenRule() {
        super(EntityType.SIREN,
                START + "\\d{3}" + SEP + "\\d{3}" + SEP + "\\d{3}" + END + NOT_FOLLOWED_BY_MORE_DIGITS,
                candidate -> luhn(strip(candidate)));
    }
}
