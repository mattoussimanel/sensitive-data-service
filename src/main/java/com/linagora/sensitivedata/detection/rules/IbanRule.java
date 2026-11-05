package com.linagora.sensitivedata.detection.rules;

import java.util.Locale;

import org.apache.commons.validator.routines.IBANValidator;
import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.domain.EntityType;

@Component
public class IbanRule extends RegexRule {

    private static final String GROUP = SEP + "[A-Z0-9]{4}";

    public IbanRule() {
        super(EntityType.IBAN,
                START + "[A-Z]{2}\\d{2}(?:" + GROUP + "){2,7}(?:" + SEP + "[A-Z0-9]{1,4})?" + END,
                candidate -> IBANValidator.getInstance().isValid(strip(candidate).toUpperCase(Locale.ROOT)));
    }
}
