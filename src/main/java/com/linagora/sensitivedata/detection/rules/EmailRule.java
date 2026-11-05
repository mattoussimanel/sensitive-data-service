package com.linagora.sensitivedata.detection.rules;

import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.domain.EntityType;

@Component
public class EmailRule extends RegexRule {

    public EmailRule() {
        super(EntityType.EMAIL,
                "[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}",
                candidate -> true);
    }
}
