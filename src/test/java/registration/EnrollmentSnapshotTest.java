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

    // --- Cross-field invariants (F-06) --------------------------------------

    @Test
    void enrolledListLargerThanCapacityIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new EnrollmentSnapshot("X", 1, List.of("L1", "L2"), List.of()),
                "more enrolled learners than capacity describes an impossible state");
    }

    @Test
    void enrolledExactlyAtCapacityIsAccepted() {
        // Boundary: full is valid; only above-capacity is not.
        EnrollmentSnapshot full = new EnrollmentSnapshot("X", 2, List.of("L1", "L2"), List.of("L3"));
        assertEquals(0, full.availableSeats());
    }

    @Test
    void duplicateIdsWithinEitherListAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new EnrollmentSnapshot("X", 3, List.of("L1", "L1"), List.of()),
                "duplicate enrolled IDs");
        assertThrows(IllegalArgumentException.class,
                () -> new EnrollmentSnapshot("X", 3, List.of(), List.of("L2", "L2")),
                "duplicate waitlisted IDs");
    }

    @Test
    void learnerInBothListsIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new EnrollmentSnapshot("X", 2, List.of("L1"), List.of("L1")),
                "dual membership violates the one-active-membership rule");
    }

    // --- Alignment with service invariants (review 2 F-03) -------------------

    @Test
    void zeroCapacityIsRejected() {
        // CourseOffering requires capacity > 0, so the service can never
        // produce a zero-capacity snapshot.
        assertThrows(IllegalArgumentException.class,
                () -> new EnrollmentSnapshot("X", 0, List.of(), List.of()),
                "capacity 0 describes an impossible offering");
    }

    @Test
    void blankLearnerIdsInEitherListAreRejected() {
        // The service rejects null/blank IDs before storing them, so a blank
        // entry in a snapshot would describe a state that cannot exist.
        assertThrows(IllegalArgumentException.class,
                () -> new EnrollmentSnapshot("X", 2, List.of("  "), List.of()),
                "blank enrolled ID");
        assertThrows(IllegalArgumentException.class,
                () -> new EnrollmentSnapshot("X", 2, List.of(), List.of("\t")),
                "blank waitlisted ID");
        assertThrows(IllegalArgumentException.class,
                () -> new EnrollmentSnapshot("X", 2, List.of("L1", " "), List.of()),
                "one blank entry poisons the list");
    }
}
