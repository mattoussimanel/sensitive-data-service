package com.linagora.sensitivedata.detection.rules;

import java.util.Locale;

import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.domain.EntityType;

/**
 * French social security number: 13 characters followed by a 2-digit key,
 * key = 97 - (first 13 digits mod 97). Corsica: 2A counts as 19 and 2B as 18.
 */
@Component
public class NirRule extends RegexRule {

    public NirRule() {
        super(EntityType.FR_NIR,
                START + "[12]" + SEP + "\\d{2}" + SEP + "\\d{2}" + SEP + "(?:\\d{2}|2[ABab])" + SEP
                        + "\\d{3}" + SEP + "\\d{3}" + SEP + "\\d{2}" + END,
                NirRule::hasValidKey);
    }

    private static boolean hasValidKey(final String candidate) {
        final String nir = strip(candidate).toUpperCase(Locale.ROOT);
        if (nir.length() != 15) {
            return false;
        }
        final String body = (nir.substring(0, 13)).replace("2A", "19").replace("2B", "18");
        final long number;
        final int key;
        try {
            number = Long.parseLong(body);
            key = Integer.parseInt(nir.substring(13));
        } catch (NumberFormatException e) {
            return false;
        }
        return key == 97 - (int) (number % 97);
    }
}
