package com.linagora.sensitivedata.detection.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.Level;

class LlmResponseParserTest {

    private static final String VALID = "{\"level\":\"HIGH\",\"categories\":[\"HR\",\"IDENTITY\"]}";

    @Test
    void validAnswerIsAccepted() throws Exception {
        final LlmAssessment assessment = LlmResponseParser.parse(VALID);

        assertEquals(Level.HIGH, assessment.level());
        assertEquals(Set.of(Category.HR, Category.IDENTITY), assessment.categories());
    }

    @Test
    void lowercaseLevelAndEmptyCategoriesAreAccepted() throws Exception {
        final LlmAssessment assessment = LlmResponseParser.parse("{\"level\":\"low\",\"categories\":[]}");

        assertEquals(Level.LOW, assessment.level());
        assertTrue(assessment.categories().isEmpty());
    }

    /**
     * The field {@code personal_data_is_subject} was asked in v1 but never used. A model (or a gateway) that still
     * sends it, with any value, must not make the answer unavailable: it is ignored, and the level and categories
     * are the same as without it.
     */
    @ParameterizedTest
    @ValueSource(strings = { "true", "false", "\"yes\"", "null", "1" })
    void theFormerSubjectFieldIsToleratedWhateverItsValueAndIgnored(final String value) throws Exception {
        final LlmAssessment assessment = LlmResponseParser.parse(
                "{\"level\":\"HIGH\",\"categories\":[\"HR\"],\"personal_data_is_subject\":" + value + "}");

        assertEquals(Level.HIGH, assessment.level());
        assertEquals(Set.of(Category.HR), assessment.categories());
    }

    @Test
    void theFormerSubjectFieldDoesNotOpenTheDoorToOtherFields() {
        assertThrows(LlmUnavailableException.class, () -> LlmResponseParser.parse(
                "{\"level\":\"HIGH\",\"categories\":[],\"personal_data_is_subject\":true,\"note\":\"x\"}"));
    }

    @Test
    void theFormerSubjectFieldTwiceIsStillADuplicateAndRefused() {
        assertThrows(LlmUnavailableException.class, () -> LlmResponseParser.parse(
                "{\"level\":\"HIGH\",\"categories\":[],\"personal_data_is_subject\":true,"
                        + "\"personal_data_is_subject\":false}"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "```json\n" + VALID + "\n```", "```\n" + VALID + "\n```",
            "  ```json " + VALID + " ```  " })
    void aSingleCodeFenceAroundTheObjectIsAccepted(final String answer) throws Exception {
        assertEquals(Level.HIGH, LlmResponseParser.parse(answer).level());
    }

    @Test
    void aHostileAnswerWithAHugeRunOfSpacesIsRefusedInLinearTime() {
        // Found by SonarQube: the pattern that stripped the code fence was quadratic on such an answer.
        final String hostile = "```" + " ".repeat(200_000) + "x";

        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> assertThrows(LlmUnavailableException.class,
                () -> LlmResponseParser.parse(hostile)));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "",
            "   ",
            "null",
            "[]",
            "I think it is HIGH",
            "Sure! " + VALID,
            VALID + " trailing text",
            "{\"level\":\"CRITICAL\",\"categories\":[]}",
            "{\"level\":\"HIGH\",\"categories\":[\"OTHER\"]}",
            "{\"level\":\"HIGH\",\"categories\":\"HR\"}",
            "{\"level\":\"HIGH\",\"categories\":[1]}",
            "{\"level\":\"HIGH\"}",
            "{\"categories\":[]}",
            "{\"categories\":[],\"personal_data_is_subject\":true}",
            "{\"level\":\"HIGH\",\"personal_data_is_subject\":true}",
            "{\"level\":\"HIGH\",\"categories\":[],\"note\":\"x\"}",
            "{\"level\":1,\"categories\":[]}",
            "{\"level\":\"LOW\",\"level\":\"HIGH\",\"categories\":[]}",
            "```json\n```json\n" + VALID + "\n```\n```",
            "{\"level\":\"HIGH\",\"categories\":[]"
    })
    void everythingElseIsRefusedWithoutEchoingTheInput(final String answer) {
        final LlmUnavailableException e = assertThrows(LlmUnavailableException.class,
                () -> LlmResponseParser.parse(answer));

        assertEquals("invalid answer", e.getMessage());
    }
}
