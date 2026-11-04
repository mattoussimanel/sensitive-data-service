package com.linagora.sensitivedata.detection.rules;

import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.domain.EntityType;

/**
 * French numbers (06 12 34 56 78, +33 6 12 34 56 78, 0033 ...) and, more loosely, international
 * numbers starting with + (8 to 15 digits in all).
 */
@Component
public class PhoneRule extends RegexRule {

    private static final String PSEP = "[ \\u00A0\\u202F\\u2010-\\u2015.-]?";
    private static final String FRENCH = "(?:(?:\\+|00)33" + PSEP + "0?|0)[1-9](?:" + PSEP + "\\d{2}){4}";
    private static final String INTERNATIONAL = "\\+\\d{1,3}(?:" + PSEP + "\\d{2,4}){2,4}";

    /** A separator followed by a digit means the number goes on: it is not a phone number. */
    private static final String NOT_CONTINUED = "(?![ \\u00A0\\u202F\\u2010-\\u2015.-]\\d)";

    public PhoneRule() {
        super(EntityType.PHONE, START + "(?:" + FRENCH + "|" + INTERNATIONAL + ")" + END + NOT_CONTINUED,
                candidate -> {
                    final int digits = strip(candidate).length();
                    return digits >= 8 && digits <= 15;
                });
    }
}
