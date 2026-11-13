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
 * French vehicle registration plates.
 *
 * <ul>
 *   <li>Current format (SIV, since 2009): {@code AB-123-CD}. The letters I, O and U are never used
 *       and the series {@code SS} is not issued, so the shape alone is a strong signal.</li>
 *   <li>Old format (before 2009): {@code 1234 AB 56}. It looks like many harmless codes, so it is
 *       only accepted right after the word "immatriculation" or "plaque".</li>
 * </ul>
 */
@Component
public class LicensePlateRule implements Rule {

    private static final String SIV_LETTERS = "[A-HJ-NP-TV-Z]{2}";

    private static final Pattern SIV = Pattern.compile(
            RegexRule.START + SIV_LETTERS + RegexRule.SEP + "\\d{3}" + RegexRule.SEP + SIV_LETTERS
                    + RegexRule.END);

    /** The context word is looked behind, so only the plate itself is reported (and masked). */
    private static final Pattern OLD = Pattern.compile(
            "(?<=(?i:immatriculation|plaque)[ :\\u00A0n°.]{1,6})\\d{1,4}" + RegexRule.SEP
                    + "[A-Z]{1,3}" + RegexRule.SEP + "(?:\\d{2,3}|2[AB])" + RegexRule.END);

    @Override
    public EntityType type() {
        return EntityType.LICENSE_PLATE;
    }

    @Override
    public List<Match> find(final PageText page) {
        final List<Match> matches = new ArrayList<>();
        final Matcher siv = SIV.matcher(page.text());
        while (siv.find()) {
            if (!RegexRule.strip(siv.group()).startsWith("SS")) {
                matches.add(new Match(EntityType.LICENSE_PLATE, page.number(), siv.start(), siv.end(), 1.0));
            }
        }
        final Matcher old = OLD.matcher(page.text());
        while (old.find()) {
            matches.add(new Match(EntityType.LICENSE_PLATE, page.number(), old.start(), old.end(), 1.0));
        }
        return matches;
    }
}
