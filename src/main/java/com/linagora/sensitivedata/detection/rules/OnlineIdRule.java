package com.linagora.sensitivedata.detection.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

/**
 * Online identifiers of a person, found only next to a word that says what they are:
 * <ul>
 *   <li>an account or device identifier after a label: {@code identifiant : jdupont42},
 *       {@code user id = u-48213}, {@code device id: 7f3a...};</li>
 *   <li>a social handle after a network or "pseudo" word: {@code Instagram : @jdupont}. A bare
 *       {@code @Override} or {@code @Autowired} of a source file has no such word and is ignored.</li>
 * </ul>
 * Only the value is reported (and so blacked out), not the label. An e-mail address is left to the
 * e-mail rule.
 */
@Component
public class OnlineIdRule implements Rule {

    private static final String VALUE = "[A-Za-z0-9][A-Za-z0-9._-]{2,63}";

    private static final Pattern ACCOUNT = Pattern.compile(
            "(?i)\\b(?:identifiant|user\\s?id|user\\s?name|username|login|account\\s?id|customer\\s?id"
                    + "|device\\s?id|id\\s+(?:utilisateur|client|compte|appareil))\\s*[:=]\\s*"
                    + "(?<value>" + VALUE + ")(?![A-Za-z0-9@._-])");

    /**
     * English without a colon: "your username is rholloway90". "is" is common, so the value must look like an
     * identifier (see {@link #looksLikeAnIdentifier}), otherwise "the login is required" would match.
     */
    private static final Pattern ACCOUNT_IS = Pattern.compile(
            "(?i)\\b(?:user\\s?id|user\\s?name|username|login|account\\s?id|customer\\s?id|device\\s?id)"
                    + "\\s{1,5}is\\s{1,5}(?<value>" + VALUE + ")(?![A-Za-z0-9@._-])");

    private static final Pattern HANDLE = Pattern.compile(
            "(?i)\\b(?:pseudo|handle|compte|account|twitter|instagram|tiktok|snapchat|facebook|linkedin|discord"
                    + "|telegram|github)\\b[^\\n@]{0,15}?(?<value>(?<![\\w.%+-])@[A-Za-z0-9_]{3,30})(?![\\w@])");

    /** Placeholders written where a value is missing. */
    private static final Set<String> EMPTY = Set.of("null", "none", "nil", "true", "false", "undefined", "xxx",
            "xxxx", "n/a", "unknown", "anonymous", "admin", "root");

    @Override
    public EntityType type() {
        return EntityType.ONLINE_ID;
    }

    @Override
    public List<Match> find(final PageText page) {
        final List<Match> matches = new ArrayList<>();
        collect(ACCOUNT.matcher(page.text()), page, matches, false);
        collect(ACCOUNT_IS.matcher(page.text()), page, matches, true);
        collect(HANDLE.matcher(page.text()), page, matches, false);
        return matches;
    }

    private void collect(final Matcher matcher, final PageText page, final List<Match> matches,
            final boolean identifierOnly) {
        while (matcher.find()) {
            final int start = matcher.start("value");
            int end = matcher.end("value");
            // The full stop that ends the sentence is not part of the identifier.
            while (end - start > 3 && page.text().charAt(end - 1) == '.') {
                end--;
            }
            final String value = page.text().substring(start, end);
            if (!EMPTY.contains(value.toLowerCase(Locale.ROOT)) && (!identifierOnly || looksLikeAnIdentifier(value))) {
                matches.add(new Match(EntityType.ONLINE_ID, page.number(), start, end, 1.0));
            }
        }
    }

    /** A digit, a dot or an underscore: "rholloway90", "marie.test", not "required" or "case-insensitive". */
    private static boolean looksLikeAnIdentifier(final String value) {
        return value.chars().anyMatch(c -> Character.isDigit(c) || c == '.' || c == '_');
    }
}
