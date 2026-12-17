package registration;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unit coverage for the immutable snapshot value object. */
class EnrollmentSnapshotTest {

    @Test
    void copiesInputListsDefensively() {
        List<String> mutableEnrolled = new ArrayList<>(List.of("L1"));
        List<String> mutableWaitlist = new ArrayList<>(List.of("L2"));

        EnrollmentSnapshot snapshot =
                new EnrollmentSnapshot("CS101", 3, mutableEnrolled, mutableWaitlist);
        mutableEnrolled.add("L3");
        mutableWaitlist.add("L4");

        assertEquals(List.of("L1"), snapshot.enrolledLearners());
        assertEquals(List.of("L2"), snapshot.waitlistedLearners());
        assertThrows(UnsupportedOperationException.class,
                () -> snapshot.enrolledLearners().add("X"));
        assertThrows(UnsupportedOperationException.class,
                () -> snapshot.waitlistedLearners().add("X"));
    }

    @Test
    void countsAndAvailableSeatsAreDerived() {
        EnrollmentSnapshot snapshot = new EnrollmentSnapshot(
                "CS101", 5, List.of("L1", "L2"), List.of("L3"));

        assertEquals(2, snapshot.enrolledCount());
        assertEquals(1, snapshot.waitlistedCount());
        assertEquals(3, snapshot.availableSeats());
        assertEquals(5, snapshot.capacity());
        assertEquals("CS101", snapshot.offeringId());
    }

    @Test
    void nullListsAreRejected() {
        assertThrows(NullPointerException.class,
                () -> new EnrollmentSnapshot("CS101", 1, null, List.of()));
        assertThrows(NullPointerException.class,
                () -> new EnrollmentSnapshot("CS101", 1, List.of(), null));
    }

    @Test
    void toStringIdentifiesState() {
        EnrollmentSnapshot snapshot = new EnrollmentSnapshot(
                "CS101-2026", 2, List.of("ASHA"), List.of("BEN"));
        String text = snapshot.toString();
        assertTrue(text.contains("CS101-2026"));
        assertTrue(text.contains("[ASHA]"));
        assertTrue(text.contains("[BEN]"));
    }

    @Test
    void invalidScalarFieldsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new EnrollmentSnapshot(null, 1, List.of(), List.of()),
                "null offeringId");
        assertThrows(IllegalArgumentException.class,
                () -> new EnrollmentSnapshot("  ", 1, List.of(), List.of()),
                "blank offeringId");
        assertThrows(IllegalArgumentException.class,
                () -> new EnrollmentSnapshot("X", -1, List.of(), List.of()),
                "negative capacity would make availableSeats() meaningless");
        assertThrows(IllegalArgumentException.class,
                () -> new EnrollmentSnapshot("X", -3, List.of(), List.of()));
    }
}
