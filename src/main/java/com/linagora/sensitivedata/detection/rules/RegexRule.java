package com.linagora.sensitivedata.detection.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

/**
 * Base of the rules: a regular expression finds the candidates as written in the page (with
 * their separators, so positions match the original text), then a validator confirms each one.
 */
abstract class RegexRule implements Rule {

    /** Optional separator between digit groups: space, no-break spaces, any dash. */
    static final String SEP = "[ \\u00A0\\u202F\\u2010-\\u2015-]?";

    /** Not glued to a letter or digit on the left. */
    static final String START = "(?<![\\dA-Za-z])";

    /** Not glued to a letter or digit on the right. */
    static final String END = "(?![\\dA-Za-z])";

    private final EntityType type;
    private final Pattern pattern;
    private final Predicate<String> validator;

    RegexRule(final EntityType type, final String regex, final Predicate<String> validator) {
        this.type = type;
        this.pattern = Pattern.compile(regex);
        this.validator = validator;
    }

    /** Removes everything that is not a letter or a digit. */
    static String strip(final String candidate) {
        return candidate.replaceAll("[^0-9A-Za-z]", "");
    }

    /** Luhn checksum on a string of digits. */
    static boolean luhn(final String digits) {
        int sum = 0;
        boolean doubleIt = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (doubleIt) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }

    @Override
    public EntityType type() {
        return type;
    }

    @Override
    public List<Match> find(final PageText page) {
        final List<Match> matches = new ArrayList<>();
        final Matcher matcher = pattern.matcher(page.text());
        while (matcher.find()) {
            if (validator.test(matcher.group())) {
                matches.add(new Match(type, page.number(), matcher.start(), matcher.end(), 1.0));
            }
        }
        return matches;
    }
}
