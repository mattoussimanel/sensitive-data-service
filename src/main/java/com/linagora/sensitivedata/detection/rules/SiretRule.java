package com.linagora.sensitivedata.detection.rules;

import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.domain.EntityType;

@Component
public class SiretRule extends RegexRule {

    public SiretRule() {
        super(EntityType.SIRET,
                START + "\\d{3}" + SEP + "\\d{3}" + SEP + "\\d{3}" + SEP + "\\d{5}" + END,
                candidate -> luhn(strip(candidate)));
    }
}
