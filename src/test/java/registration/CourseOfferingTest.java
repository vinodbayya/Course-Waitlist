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
    void offeringIdIsTrimmedAtConstruction() {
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
}
