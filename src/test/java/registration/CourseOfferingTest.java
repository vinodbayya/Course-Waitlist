package registration;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unit coverage for the immutable offering record. */
class CourseOfferingTest {

    @Test
    void offeringIdIsStrippedAtConstruction() {
        CourseOffering offering = new CourseOffering("  CS101  ", 2, Set.of("A"));
        assertEquals("CS101", offering.offeringId());
    }

    @Test
    void requiredPrerequisitesAreDefensivelyCopied() {
        Set<String> mutable = new HashSet<>(Set.of("ALG101"));
        CourseOffering offering = new CourseOffering("CS101", 2, mutable);

        mutable.add("PHY101"); // caller mutates after construction

        assertEquals(Set.of("ALG101"), offering.requiredPrerequisites(),
                "later caller mutation must not affect the record");
        assertThrows(UnsupportedOperationException.class,
                () -> offering.requiredPrerequisites().add("CHM101"),
                "accessor must expose an unmodifiable set");
    }

    @Test
    void nullPrerequisitesBecomeEmptySet() {
        CourseOffering offering = new CourseOffering("CS101", 1, null);
        assertTrue(offering.requiredPrerequisites().isEmpty());
    }

    @Test
    void invalidArgumentsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new CourseOffering(null, 1, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new CourseOffering("  ", 1, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new CourseOffering("CS101", 0, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new CourseOffering("CS101", -3, Set.of()));
    }

    @Test
    void equalityFollowsRecordComponents() {
        CourseOffering a = new CourseOffering("CS101", 2, Set.of("ALG101"));
        CourseOffering b = new CourseOffering("CS101", 2, Set.of("ALG101"));
        CourseOffering c = new CourseOffering("CS101", 3, Set.of("ALG101"));

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);
        assertTrue(a.toString().contains("CS101"), "toString should identify the offering");
    }

    @Test
    void blankOrNullPrerequisiteEntriesAreRejected() {
        // A blank prerequisite ID can never be recorded by the registry, so an
        // offering requiring it would be eligible-to-nobody: reject up front.
        assertThrows(IllegalArgumentException.class,
                () -> new CourseOffering("X", 1, Set.of("  ")),
                "blank prerequisite entry");
        assertThrows(IllegalArgumentException.class,
                () -> new CourseOffering("X", 1, Set.of("ALG101", " ")),
                "one blank entry poisons the whole set");

        Set<String> withNull = new HashSet<>();
        withNull.add("ALG101");
        withNull.add(null);
        assertThrows(IllegalArgumentException.class,
                () -> new CourseOffering("X", 1, withNull),
                "IAE (not raw NPE) for null entries, consistent with other validators");
    }

    // --- Normalization parity with the registry (F-01) ----------------------

    @Test
    void requiredPrerequisitesAreStrippedAtConstruction() {
        // The registry strips prerequisite IDs when storing completions; if
        // the offering kept the raw padded form, " ALG101 " could never match
        // a completion recorded as "ALG101" and the learner would be wrongly
        // judged ineligible.
        CourseOffering offering = new CourseOffering("X", 1, Set.of(" ALG101 "));
        assertEquals(Set.of("ALG101"), offering.requiredPrerequisites(),
                "requirement stored in canonical form");
    }

    @Test
    void paddedAndCanonicalPrerequisiteFormsCollapseToOneRequirement() {
        CourseOffering offering = new CourseOffering("X", 1,
                Set.of("ALG101", " ALG101 ", "\tALG101\n"));
        assertEquals(1, offering.requiredPrerequisites().size(),
                "whitespace variants are one requirement, not three");
        assertEquals(Set.of("ALG101"), offering.requiredPrerequisites());
    }
}
