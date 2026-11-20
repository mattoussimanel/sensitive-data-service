package com.linagora.sensitivedata.detection.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

class OnlineIdRuleTest {

    private final OnlineIdRule rule = new OnlineIdRule();

    @Test
    void findsAnAccountIdentifierAndReportsOnlyTheValue() {
        final String text = "Compte client, identifiant : jdupont42 (actif)";
        final int start = text.indexOf("jdupont42");

        final List<Match> matches = rule.find(new PageText(2, text));

        assertEquals(1, matches.size());
        assertEquals(EntityType.ONLINE_ID, matches.get(0).type());
        assertEquals(2, matches.get(0).page());
        assertEquals(start, matches.get(0).start());
        assertEquals(start + "jdupont42".length(), matches.get(0).end());
    }

    @ParameterizedTest
    @ValueSource(strings = {"user id = u-48213", "Username: marie.test", "device id: 7f3a9c0e11b2",
            "ID utilisateur : 884213", "login:jdupont42", "Customer ID: C-2025-0042"})
    void findsTheUsualLabels(final String text) {
        assertEquals(1, rule.find(new PageText(1, text)).size(), text);
    }

    @Test
    void findsASocialHandleAfterANetworkWord() {
        final String text = "Suivez-nous sur Instagram : @jdupont_42";
        final int start = text.indexOf("@jdupont");

        final List<Match> matches = rule.find(new PageText(1, text));

        assertEquals(1, matches.size());
        assertEquals(start, matches.get(0).start());
        assertEquals(text.length(), matches.get(0).end());
    }

    @Test
    void aBareAnnotationOrMentionIsIgnored() {
        assertTrue(rule.find(new PageText(1, "@Override public void run() { } @Autowired service")).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"identifiant : null", "login = admin", "user id: xxx", "username: ab", "identifiant : "})
    void placeholdersAndTooShortValuesAreIgnored(final String text) {
        assertTrue(rule.find(new PageText(1, text)).isEmpty(), text);
    }

    @Test
    void anEmailUsedAsLoginIsLeftToTheEmailRule() {
        assertTrue(rule.find(new PageText(1, "login : jean.test@example.org")).isEmpty());
    }

    /** D8: "your username is rholloway90" has no colon. */
    @ParameterizedTest
    @ValueSource(strings = {"Your username is rholloway90.", "your login is jdupont42", "The user name is marie.test",
            "Account ID is C-2025-0042", "Her customer id is 884213"})
    void findsAnIdentifierIntroducedByIs(final String text) {
        final List<Match> matches = rule.find(new PageText(1, text));

        assertEquals(1, matches.size(), text);
        final String value = text.substring(matches.get(0).start(), matches.get(0).end());
        assertTrue(value.matches(".*[0-9._-].*"), "only the identifier, not the sentence: " + value);
        assertFalse(value.endsWith("."), "not the full stop of the sentence: " + value);
    }

    @Test
    void theFullStopThatEndsASentenceIsNotPartOfTheValue() {
        final String text = "Identifiant : jdupont42.";

        final List<Match> matches = rule.find(new PageText(1, text));

        assertEquals(1, matches.size());
        assertEquals("jdupont42", text.substring(matches.get(0).start(), matches.get(0).end()));
    }

    /** "is" is common English: only a value that looks like an identifier (a digit or . _ -) counts. */
    @ParameterizedTest
    @ValueSource(strings = {"The login is required", "Your username is invalid", "The username is case-insensitive",
            "The user id is optional here", "Your account id is shown below", "login is"})
    void aWordAfterIsIsNotAnIdentifier(final String text) {
        assertTrue(rule.find(new PageText(1, text)).isEmpty(), text);
    }

    @Test
    void aLabelWithoutAValueIsIgnored() {
        assertTrue(rule.find(new PageText(1, "Merci de saisir votre identifiant et votre mot de passe")).isEmpty());
    }
}
