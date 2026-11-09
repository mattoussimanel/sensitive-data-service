package com.linagora.sensitivedata.detection.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

/**
 * A date written right after "né(e) le" or "date de naissance". The keyword is required: a bare
 * date (an invoice date, a version date) is not birth data. Only the date itself is matched.
 */
@Component
public class BirthDateRule implements Rule {

    private static final String NUMERIC = "\\d{1,2}[/.\\-]\\d{1,2}[/.\\-](?:\\d{4}|\\d{2})";
    private static final String LITERAL = "\\d{1,2}(?:er)?\\s+(?:janvier|f[ée]vrier|mars|avril|mai|juin|juillet"
            + "|ao[uû]t|septembre|octobre|novembre|d[ée]cembre)\\s+\\d{4}";

    private static final Pattern PATTERN = Pattern.compile(
            // [\s:]{0,40} (bounded, one class) instead of \s*:?\s*: two stretches of spaces around an
            // optional colon made the match quadratic on a long run of spaces (found by SonarQube).
            "(?<!\\p{L})(?:n[ée]e?\\s+le|date\\s+de\\s+naissance)[\\s:]{0,40}(" + NUMERIC + "|" + LITERAL + ")",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    @Override
    public EntityType type() {
        return EntityType.BIRTH_DATE;
    }

    @Override
    public List<Match> find(final PageText page) {
        final List<Match> matches = new ArrayList<>();
        final Matcher matcher = PATTERN.matcher(page.text());
        while (matcher.find()) {
            if (plausible(matcher.group(1))) {
                matches.add(new Match(EntityType.BIRTH_DATE, page.number(), matcher.start(1), matcher.end(1), 1.0));
            }
        }
        return matches;
    }

    /** Numeric dates must have a real day and month; written-out dates are already limited to month names. */
    private static boolean plausible(final String date) {
        if (!date.matches(NUMERIC)) {
            return true;
        }
        final String[] parts = date.split("[/.\\-]");
        final int day = Integer.parseInt(parts[0]);
        final int month = Integer.parseInt(parts[1]);
        return day >= 1 && day <= 31 && month >= 1 && month <= 12;
    }
}
