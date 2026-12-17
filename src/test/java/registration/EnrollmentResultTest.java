package registration;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unit coverage for operation results and the outcome enum contract. */
class EnrollmentResultTest {

    @Test
    void ofFactoryCarriesOutcomeWithoutPromotion() {
        EnrollmentResult result = EnrollmentResult.of(EnrollmentOutcome.ENROLLED);
        assertEquals(EnrollmentOutcome.ENROLLED, result.outcome());
        assertNull(result.promotedLearnerId());
        assertFalse(result.isPromotion());
    }

    @Test
    void promotedFactoryCarriesOutcomeAndLearnerId() {
        EnrollmentResult result = EnrollmentResult.promoted("L7");
        assertEquals(EnrollmentOutcome.DROPPED_AND_PROMOTED, result.outcome());
        assertEquals("L7", result.promotedLearnerId());
        assertTrue(result.isPromotion());
    }

    @Test
    void promotedFactoryRejectsNullOrBlankId() {
        assertThrows(IllegalArgumentException.class, () -> EnrollmentResult.promoted(null));
        assertThrows(IllegalArgumentException.class, () -> EnrollmentResult.promoted("   "));
    }

    @Test
    void toStringShowsOutcomeAndOptionalPromotedLearner() {
        assertEquals("ENROLLED", EnrollmentResult.of(EnrollmentOutcome.ENROLLED).toString());
        assertEquals("DROPPED_AND_PROMOTED(L7)", EnrollmentResult.promoted("L7").toString());
    }

    @Test
    void outcomeEnumExposesExactlyTheTenDocumentedConstants() {
        assertEquals(List.of(
                "ENROLLED", "WAITLISTED", "ALREADY_ENROLLED", "ALREADY_WAITLISTED",
                "PREREQUISITE_NOT_MET", "DROPPED", "DROPPED_AND_PROMOTED",
                "WAITLIST_CANCELLED", "NOT_ENROLLED", "INVALID_REQUEST"),
                java.util.Arrays.stream(EnrollmentOutcome.values())
                        .map(Enum::name)
                        .toList(),
                "renaming/removing an outcome would break the documented API");
    }

    @Test
    void canonicalConstructorRejectsInconsistentState() {
        assertThrows(IllegalArgumentException.class, () -> new EnrollmentResult(null, null),
                "null outcome would NPE on any outcome() use");
        assertThrows(IllegalArgumentException.class,
                () -> new EnrollmentResult(EnrollmentOutcome.DROPPED_AND_PROMOTED, null),
                "promotion outcome without a learner ID");
        assertThrows(IllegalArgumentException.class,
                () -> new EnrollmentResult(EnrollmentOutcome.DROPPED_AND_PROMOTED, "  "),
                "promotion outcome with a blank learner ID");
        assertThrows(IllegalArgumentException.class,
                () -> new EnrollmentResult(EnrollmentOutcome.ENROLLED, "L1"),
                "learner ID on a non-promotion outcome");
        assertThrows(IllegalArgumentException.class, () -> EnrollmentResult.of(null),
                "factory must enforce the same invariant");
    }

    @Test
    void validDirectConstructionStillWorks() {
        EnrollmentResult plain = new EnrollmentResult(EnrollmentOutcome.WAITLISTED, null);
        assertFalse(plain.isPromotion());
        EnrollmentResult promoted = new EnrollmentResult(EnrollmentOutcome.DROPPED_AND_PROMOTED, "L7");
        assertTrue(promoted.isPromotion());
        assertEquals("L7", promoted.promotedLearnerId());
    }
}
