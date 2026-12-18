package registration;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unit coverage for the in-memory eligibility source of truth. */
class InMemoryPrerequisiteRegistryTest {

    private final InMemoryPrerequisiteRegistry registry = new InMemoryPrerequisiteRegistry();

    @Test
    void eligibleOnlyWhenEveryRequiredPrerequisiteIsCompleted() {
        registry.recordCompletion("L1", "ALG101");
        registry.recordCompletion("L1", "PHY101");

        assertTrue(registry.meetsPrerequisites("L1", Set.of("ALG101", "PHY101")));
        assertTrue(registry.meetsPrerequisites("L1", Set.of("ALG101")));
        assertFalse(registry.meetsPrerequisites("L1", Set.of("ALG101", "CHM101")),
                "missing CHM101 must fail eligibility");
    }

    @Test
    void unknownLearnerIsNotEligible() {
        registry.recordCompletion("L1", "ALG101");
        assertFalse(registry.meetsPrerequisites("L9", Set.of("ALG101")));
    }

    @Test
    void emptyRequirementSetIsAlwaysMet() {
        assertFalse(registry.meetsPrerequisites("L1", null),
                "null requirement set is a programming error, not eligibility");
        assertTrue(registry.meetsPrerequisites("never-seen", Set.of()));
    }

    @Test
    void nullLearnerIdReturnsFalse() {
        assertFalse(registry.meetsPrerequisites(null, Set.of("ALG101")));
    }

    @Test
    void removeCompletionRevokesEligibility() {
        registry.recordCompletion("L1", "ALG101");
        assertTrue(registry.meetsPrerequisites("L1", Set.of("ALG101")));

        registry.removeCompletion("L1", "ALG101");

        assertFalse(registry.meetsPrerequisites("L1", Set.of("ALG101")),
                "removing a completion must revoke eligibility (models regression while waiting)");
    }

    @Test
    void removeCompletionForUnknownLearnerIsANoOp() {
        registry.removeCompletion("ghost", "ALG101"); // must not throw
        assertFalse(registry.meetsPrerequisites("ghost", Set.of("ALG101")));
    }

    @Test
    void recordCompletionRejectsNullOrBlankArguments() {
        assertThrows(IllegalArgumentException.class, () -> registry.recordCompletion(null, "A"));
        assertThrows(IllegalArgumentException.class, () -> registry.recordCompletion("  ", "A"));
        assertThrows(IllegalArgumentException.class, () -> registry.recordCompletion("L1", null));
        assertThrows(IllegalArgumentException.class, () -> registry.recordCompletion("L1", " "));
    }

    @Test
    void recordCompletionsAddsEveryPrerequisiteInBulk() {
        registry.recordCompletions("L1", Set.of("ALG101", "PHY101", "CHM101"));
        assertTrue(registry.meetsPrerequisites("L1", Set.of("ALG101", "PHY101", "CHM101")));
    }

    @Test
    void repeatedCompletionsAreIdempotent() {
        registry.recordCompletion("L1", "ALG101");
        registry.recordCompletion("L1", "ALG101"); // set semantics, no duplicate state

        assertTrue(registry.meetsPrerequisites("L1", Set.of("ALG101")));
    }

    @Test
    void recordCompletionsRejectsBlankElementWithoutPartialMutation() {
        // LinkedHashSet pins iteration order: the valid element is offered
        // first, so a lazy validator would persist it before throwing (the
        // defect this test guards against).
        Set<String> mixed = new java.util.LinkedHashSet<>(List.of("ALG101", " "));

        assertThrows(IllegalArgumentException.class,
                () -> registry.recordCompletions("L1", mixed));
        assertFalse(registry.meetsPrerequisites("L1", Set.of("ALG101")),
                "caller saw an exception: no element may have been persisted");
    }

    @Test
    void recordCompletionsRejectsNullSet() {
        assertThrows(IllegalArgumentException.class,
                () -> registry.recordCompletions("L1", null));
        assertFalse(registry.meetsPrerequisites("L1", Set.of("ALG101")));
    }

    @Test
    void recordCompletionsWithEmptySetIsANoOp() {
        // Set semantics: nothing to add, so no completion state appears.
        registry.recordCompletions("L1", Set.of());
        assertFalse(registry.meetsPrerequisites("L1", Set.of("ALG101")),
                "an empty bulk record must not make anyone eligible");
    }

    @Test
    void removeCompletionOfUnrecordedPrerequisiteIsANoOp() {
        registry.recordCompletion("L1", "ALG101");

        registry.removeCompletion("L1", "PHY101"); // never recorded: no change

        assertTrue(registry.meetsPrerequisites("L1", Set.of("ALG101")),
                "existing completion untouched by removing an absent one");
    }

    @Test
    void removeCompletionRejectsNullOrBlankPrerequisiteId() {
        // Same IAE contract as every other entry point (was a raw NPE).
        assertThrows(IllegalArgumentException.class,
                () -> registry.removeCompletion("L1", null));
        assertThrows(IllegalArgumentException.class,
                () -> registry.removeCompletion("L1", " "));
        assertThrows(IllegalArgumentException.class,
                () -> registry.removeCompletion(null, "ALG101"));
    }

    // --- Boundary normalization parity with the service (F-08) ---------------

    @Test
    void paddedLearnerIdsAreNormalizedLikeTheServiceBoundary() {
        // The service strips before lookup; if the registry did not, a
        // completion recorded for " L1 " would never be found for "L1" and
        // the learner would be wrongly judged ineligible.
        registry.recordCompletion(" L1 ", "ALG101");
        assertTrue(registry.meetsPrerequisites("L1", Set.of("ALG101")),
                "padded record must be found under the canonical ID");
        assertTrue(registry.meetsPrerequisites("  L1", Set.of("ALG101")),
                "padded lookup must find the canonical record");

        registry.recordCompletions(" L1 ", Set.of("PHY101"));
        assertTrue(registry.meetsPrerequisites("L1", Set.of("ALG101", "PHY101")),
                "bulk record normalizes the learner ID too");

        registry.removeCompletion(" L1 ", "ALG101");
        assertFalse(registry.meetsPrerequisites("L1", Set.of("ALG101")),
                "removal through a padded ID must revoke the canonical record");
        assertTrue(registry.meetsPrerequisites("L1", Set.of("PHY101")),
                "only the targeted completion is removed");
    }

    @Test
    void blankAfterStripStillThrowsAtEveryEntryPoint() {
        // Unicode whitespace counts as blank here, matching isBlank()/strip()
        // used by the service and CourseOffering.
        assertThrows(IllegalArgumentException.class,
                () -> registry.recordCompletion("\u3000", "ALG101"));
        assertThrows(IllegalArgumentException.class,
                () -> registry.removeCompletion("\u3000", "ALG101"));
        assertThrows(IllegalArgumentException.class,
                () -> registry.recordCompletions("L1", Set.of("\u3000")));
        assertFalse(registry.meetsPrerequisites("\u3000", Set.of("ALG101")),
                "blank padded ID never matches a record");
    }
}
