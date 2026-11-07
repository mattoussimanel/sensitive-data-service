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

    private static final String VALID =
            "{\"level\":\"HIGH\",\"categories\":[\"HR\",\"IDENTITY\"],\"personal_data_is_subject\":true}";

    @Test
    void validAnswerIsAccepted() throws Exception {
        final LlmAssessment assessment = LlmResponseParser.parse(VALID);

        assertEquals(Level.HIGH, assessment.level());
        assertEquals(Set.of(Category.HR, Category.IDENTITY), assessment.categories());
        assertTrue(assessment.personalDataIsSubject());
    }

    @Test
    void lowercaseLevelAndEmptyCategoriesAreAccepted() throws Exception {
        final LlmAssessment assessment = LlmResponseParser.parse(
                "{\"level\":\"low\",\"categories\":[],\"personal_data_is_subject\":false}");

        assertEquals(Level.LOW, assessment.level());
        assertTrue(assessment.categories().isEmpty());
        assertFalse(assessment.personalDataIsSubject());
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
            "{\"level\":\"CRITICAL\",\"categories\":[],\"personal_data_is_subject\":true}",
            "{\"level\":\"HIGH\",\"categories\":[\"OTHER\"],\"personal_data_is_subject\":true}",
            "{\"level\":\"HIGH\",\"categories\":\"HR\",\"personal_data_is_subject\":true}",
            "{\"level\":\"HIGH\",\"categories\":[1],\"personal_data_is_subject\":true}",
            "{\"level\":\"HIGH\",\"categories\":[]}",
            "{\"categories\":[],\"personal_data_is_subject\":true}",
            "{\"level\":\"HIGH\",\"personal_data_is_subject\":true}",
            "{\"level\":\"HIGH\",\"categories\":[],\"personal_data_is_subject\":\"yes\"}",
            "{\"level\":\"HIGH\",\"categories\":[],\"personal_data_is_subject\":true,\"note\":\"x\"}",
            "{\"level\":1,\"categories\":[],\"personal_data_is_subject\":true}",
            "{\"level\":\"LOW\",\"level\":\"HIGH\",\"categories\":[],\"personal_data_is_subject\":true}",
            "```json\n```json\n" + VALID + "\n```\n```",
            "{\"level\":\"HIGH\",\"categories\":[],\"personal_data_is_subject\":true"
    })
    void everythingElseIsRefusedWithoutEchoingTheInput(final String answer) {
        final LlmUnavailableException e = assertThrows(LlmUnavailableException.class,
                () -> LlmResponseParser.parse(answer));

        assertEquals("invalid answer", e.getMessage());
    }
}
