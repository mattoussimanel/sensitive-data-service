package com.linagora.sensitivedata.detection.rules;

import org.apache.commons.validator.routines.CreditCardValidator;
import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.domain.EntityType;

@Component
public class CreditCardRule extends RegexRule {

    private static final CreditCardValidator VALIDATOR = new CreditCardValidator();

    public CreditCardRule() {
        super(EntityType.CREDIT_CARD, START + "\\d(?:" + SEP + "\\d){12,18}" + END,
                candidate -> VALIDATOR.isValid(strip(candidate)));
    }
}
