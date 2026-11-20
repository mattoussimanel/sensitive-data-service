package com.linagora.sensitivedata.detection.rules;

import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.domain.EntityType;

/**
 * An e-mail address. The local part may only start where the previous character is not one of its own: without that,
 * a long run of letters and digits with no "@" (a base64 blob, a minified file) was scanned again from every
 * character, which is quadratic. On a text of a few hundred thousand characters that never ended, and a regular
 * expression cannot be interrupted, so the time limit could not stop it. The labels of the domain are bounded
 * (63 characters each, at most 127 labels, as in the standard): a repeated group is matched by recursion, and a
 * domain of a hundred thousand labels overflowed the stack.
 */
@Component
public class EmailRule extends RegexRule {

    public EmailRule() {
        super(EntityType.EMAIL,
                "(?<![A-Za-z0-9._%+-])[A-Za-z0-9._%+-]+@[A-Za-z0-9-]{1,63}(?:\\.[A-Za-z0-9-]{1,63}){0,126}"
                        + "\\.[A-Za-z]{2,63}",
                candidate -> true);
    }
}
