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
 * A date written right after a birth keyword: "né(e) le" or "date de naissance" in French, "date of birth",
 * "birth date", "DOB" or "born (on)" in English (specification 2: French and English). The keyword is
 * required: a bare date (an invoice date, a version date) is not birth data. Only the date itself is matched.
 */
@Component
public class BirthDateRule implements Rule {

    private static final String NUMERIC = "\\d{1,2}[/.\\-]\\d{1,2}[/.\\-](?:\\d{4}|\\d{2})";
    private static final String LITERAL = "\\d{1,2}(?:er)?\\s+(?:janvier|f[ée]vrier|mars|avril|mai|juin|juillet"
            + "|ao[uû]t|septembre|octobre|novembre|d[ée]cembre)\\s+\\d{4}";
    private static final String EN_MONTH = "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?"
            + "|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?";
    /** 14 March 1984, 14th March 1984, 1 Sept. 1975. */
    private static final String EN_DAY_FIRST = "\\d{1,2}(?:st|nd|rd|th)?\\s+" + EN_MONTH + "\\s+\\d{4}";
    /** March 14, 1984, March 14th, 1984. */
    private static final String EN_MONTH_FIRST = EN_MONTH + "\\s+\\d{1,2}(?:st|nd|rd|th)?,?\\s+\\d{4}";

    private static final Pattern PATTERN = Pattern.compile(
            // [\s:]{0,40} (bounded, one class) instead of \s*:?\s*: two stretches of spaces around an
            // optional colon made the match quadratic on a long run of spaces (found by SonarQube).
            "(?<!\\p{L})(?:n[ée]e?\\s+le|date\\s+de\\s+naissance|date\\s+of\\s+birth|birth\\s?date|d\\.?o\\.?b\\.?"
                    + "|born(?:\\s{1,5}on)?)[\\s:]{0,40}("
                    + NUMERIC + "|" + LITERAL + "|" + EN_DAY_FIRST + "|" + EN_MONTH_FIRST + ")",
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

    /**
     * Numeric dates must have a real day and month, in either order (14/03/1984 in France, 03/14/1984 in the
     * United States); written-out dates are already limited to month names.
     */
    private static boolean plausible(final String date) {
        if (!date.matches(NUMERIC)) {
            return true;
        }
        final String[] parts = date.split("[/.\\-]");
        final int first = Integer.parseInt(parts[0]);
        final int second = Integer.parseInt(parts[1]);
        return first >= 1 && second >= 1 && (first <= 31 && second <= 12 || first <= 12 && second <= 31);
    }
}
