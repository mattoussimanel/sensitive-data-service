package com.linagora.sensitivedata.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.linagora.sensitivedata.api.dto.FileResult;
import com.linagora.sensitivedata.api.dto.FindingDto;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.Decision;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Level;
import com.linagora.sensitivedata.domain.ReasonCode;

/**
 * D10: the service recommends, the caller applies. The decision is a pure function of the result and of the policy of
 * the client. The rule that matters most: an analysis that is not complete is never "allow".
 */
class DecisionEngineTest {

    private static final ClientPolicy DEFAULT = ClientPolicy.defaults();

    private static FindingDto finding(final EntityType type) {
        return new FindingDto(type, type.category(), 1, DetectorName.rules);
    }

    private static FileResult analyzed(final Level level, final Boolean complete, final FindingDto... findings) {
        return new FileResult("a.txt", null, FileResult.Status.analyzed, null, null, level == null ? null : 10, level,
                List.of(), "s", List.of(findings), null, Map.of(), List.of(), false, complete, null, null, null);
    }

    @Test
    void theDefaultTableIsLowAllowMediumReviewHighBlock() {
        assertEquals(Decision.allow, ClientPolicy.defaults().forLevel(Level.LOW));
        assertEquals(Decision.review, ClientPolicy.defaults().forLevel(Level.MEDIUM));
        assertEquals(Decision.block, ClientPolicy.defaults().forLevel(Level.HIGH));
    }

    @Test
    void aCompleteAnalysisFollowsTheTableOfItsLevel() {
        assertEquals(Decision.allow, DecisionEngine.decide(analyzed(Level.LOW, true), DEFAULT).decision());
        assertEquals(Decision.review, DecisionEngine.decide(analyzed(Level.MEDIUM, true), DEFAULT).decision());
        assertEquals(Decision.block, DecisionEngine.decide(analyzed(Level.HIGH, true), DEFAULT).decision());
        assertEquals(List.of("LEVEL_HIGH"), DecisionEngine.decide(analyzed(Level.HIGH, true), DEFAULT).reasons());
    }

    @Test
    void anIncompleteAnalysisIsNeverAllowed() {
        // No level (the NER did not finish): to be looked at by a person.
        final Decision noLevel = DecisionEngine.decide(analyzed(null, false), DEFAULT).decision();
        // A level from the rules and the NER, but the LLM failed: complete is false.
        final Decision llmFailed = DecisionEngine.decide(analyzed(Level.LOW, false), DEFAULT).decision();

        assertEquals(Decision.review, noLevel);
        assertEquals(Decision.review, llmFailed);
        assertEquals(List.of("INCOMPLETE_ANALYSIS"), DecisionEngine.decide(analyzed(null, false), DEFAULT).reasons());
    }

    /**
     * The proof that matters for LinShare and Twake: whatever the policy of a client, even one that allows every level
     * and blocks nothing, a result that is not complete is NEVER {@code allow}. Every level (including no level), and
     * {@code complete} false or missing, give {@code review}.
     */
    @Test
    void anIncompleteAnalysisIsNeverAllowedWhateverThePolicyAndTheLevel() {
        final ClientPolicy allowsEverything = new ClientPolicy(
                Map.of(Level.LOW, Decision.allow, Level.MEDIUM, Decision.allow, Level.HIGH, Decision.allow),
                Set.of(), Set.of());

        for (final ClientPolicy policy : new ClientPolicy[] { allowsEverything, DEFAULT }) {
            for (final Level level : new Level[] { null, Level.LOW, Level.MEDIUM, Level.HIGH }) {
                for (final Boolean complete : new Boolean[] { false, null }) {
                    final DecisionResult result = DecisionEngine.decide(analyzed(level, complete), policy);

                    assertEquals(Decision.review, result.decision(), "level " + level + ", complete " + complete);
                    assertEquals(List.of("INCOMPLETE_ANALYSIS"), result.reasons());
                }
            }
        }
    }

    @Test
    void aBlockedTypeBlocksWhateverTheLevelAndEvenWhenIncomplete() {
        final ClientPolicy strict = new ClientPolicy(null, Set.of(EntityType.IBAN), Set.of());

        final DecisionResult complete = DecisionEngine.decide(analyzed(Level.LOW, true, finding(EntityType.IBAN)), strict);
        final DecisionResult incomplete = DecisionEngine.decide(analyzed(null, false, finding(EntityType.IBAN)), strict);

        assertEquals(Decision.block, complete.decision());
        assertEquals(List.of("TYPE_IBAN"), complete.reasons());
        assertEquals(Decision.block, incomplete.decision(), "what was found is enough to block");
    }

    @Test
    void aReviewCategoryAsksForAPersonEvenWhenTheLevelIsLow() {
        final ClientPolicy careful = new ClientPolicy(null, Set.of(), Set.of(Category.HEALTH));

        final DecisionResult result = DecisionEngine.decide(analyzed(Level.LOW, true, finding(EntityType.HEALTH)), careful);

        assertEquals(Decision.review, result.decision());
        assertEquals(List.of("CATEGORY_HEALTH"), result.reasons());
    }

    @Test
    void aBlockedTypeWinsOverAReviewCategory() {
        final ClientPolicy both = new ClientPolicy(null, Set.of(EntityType.HEALTH), Set.of(Category.HEALTH));

        assertEquals(Decision.block,
                DecisionEngine.decide(analyzed(Level.LOW, true, finding(EntityType.HEALTH)), both).decision());
    }

    @Test
    void aClientCanChooseRedactForAMediumLevel() {
        final ClientPolicy redacting = new ClientPolicy(Map.of(Level.MEDIUM, Decision.redact), Set.of(), Set.of());

        assertEquals(Decision.redact, DecisionEngine.decide(analyzed(Level.MEDIUM, true), redacting).decision());
        assertEquals(Decision.block, DecisionEngine.decide(analyzed(Level.HIGH, true), redacting).decision(),
                "a level the client did not write keeps the default");
    }

    @Test
    void aFileThatWasNotAnalysedHasNoDecision() {
        assertNull(DecisionEngine.decide(FileResult.skipped("a.txt", ReasonCode.EMPTY_FILE), DEFAULT));
        assertNull(DecisionEngine.decide(FileResult.error("a.txt", ReasonCode.INTERNAL_ERROR), DEFAULT));
    }
}
