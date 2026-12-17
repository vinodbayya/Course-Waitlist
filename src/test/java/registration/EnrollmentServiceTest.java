package registration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Functional acceptance coverage: available/full capacity, duplicate requests,
 * sequential FIFO promotion, prerequisite failure at request and promotion
 * time, eligibility changes while waiting, invalid/repeated drops, waitlist
 * cancellation, snapshot immutability, and lookup-failure semantics.
 */
class EnrollmentServiceTest {

    private static final Set<String> PREREQ = Set.of("ALG101");
    private static final String L1 = "L1";
    private static final String L2 = "L2";
    private static final String L3 = "L3";
    private static final String L4 = "L4";
    private static final String L5 = "L5";

    private InMemoryPrerequisiteRegistry registry;
    private EnrollmentService service;

    @BeforeEach
    void setUp() {
        registry = new InMemoryPrerequisiteRegistry();
        for (String id : List.of(L1, L2, L3, L4, L5)) {
            registry.recordCompletion(id, "ALG101");
        }
        service = serviceWithCapacity(2);
    }

    private EnrollmentService serviceWithCapacity(int capacity) {
        return new EnrollmentService(new CourseOffering("CS101", capacity, PREREQ), registry);
    }

    // --- AC1: available capacity -------------------------------------------

    @Test
    void enrollsWhenCapacityAvailable() {
        assertEquals(EnrollmentOutcome.ENROLLED, service.enroll(L1).outcome());
        assertEquals(EnrollmentOutcome.ENROLLED, service.enroll(L2).outcome());

        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(List.of(L1, L2), snap.enrolledLearners());
        assertTrue(snap.waitlistedLearners().isEmpty());
        assertEquals(0, snap.availableSeats());
    }

    // --- AC2: full capacity + duplicate requests ----------------------------

    @Test
    void waitlistsWhenFull() {
        service.enroll(L1);
        service.enroll(L2);

        assertEquals(EnrollmentOutcome.WAITLISTED, service.enroll(L3).outcome());
        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(List.of(L3), snap.waitlistedLearners());
        assertEquals(2, snap.enrolledCount());
    }

    @Test
    void duplicateEnrollReturnsAlreadyEnrolledWithoutMutation() {
        service.enroll(L1);
        service.enroll(L2);

        assertEquals(EnrollmentOutcome.ALREADY_ENROLLED, service.enroll(L1).outcome());
        assertEquals(List.of(L1, L2), service.snapshot().enrolledLearners());
        assertTrue(service.snapshot().waitlistedLearners().isEmpty());
    }

    @Test
    void duplicateWaitlistRequestDoesNotDuplicateQueueEntry() {
        service.enroll(L1);
        service.enroll(L2);
        service.enroll(L3);

        assertEquals(EnrollmentOutcome.ALREADY_WAITLISTED, service.enroll(L3).outcome());
        assertEquals(List.of(L3), service.snapshot().waitlistedLearners());
    }

    // --- AC3: FIFO promotion ------------------------------------------------

    @Test
    void dropPromotesEarliestWaitlistedLearnerInExactOrder() {
        service.enroll(L1);
        service.enroll(L2);
        service.enroll(L3);
        service.enroll(L4);
        service.enroll(L5); // queue: L3, L4, L5

        EnrollmentResult first = service.drop(L1);
        assertEquals(EnrollmentOutcome.DROPPED_AND_PROMOTED, first.outcome());
        assertEquals(L3, first.promotedLearnerId());
        assertEquals(List.of(L2, L3), service.snapshot().enrolledLearners());
        assertEquals(List.of(L4, L5), service.snapshot().waitlistedLearners());

        EnrollmentResult second = service.drop(L2);
        assertEquals(L4, second.promotedLearnerId());
        assertEquals(List.of(L3, L4), service.snapshot().enrolledLearners());
        assertEquals(List.of(L5), service.snapshot().waitlistedLearners());
    }

    @Test
    void dropWithoutWaitlistReturnsDroppedAndLeavesSeatOpen() {
        service.enroll(L1);
        service.enroll(L2);

        EnrollmentResult result = service.drop(L1);
        assertEquals(EnrollmentOutcome.DROPPED, result.outcome());
        assertNull(result.promotedLearnerId());
        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(List.of(L2), snap.enrolledLearners());
        assertEquals(1, snap.availableSeats());
    }

    // --- AC4: ineligible learner is not enrolled or promoted ----------------

    @Test
    void rejectsIneligibleLearnerAtRequestTime() {
        registry.removeCompletion(L3, "ALG101");

        assertEquals(EnrollmentOutcome.PREREQUISITE_NOT_MET, service.enroll(L3).outcome());
        EnrollmentSnapshot snap = service.snapshot();
        assertTrue(snap.enrolledLearners().isEmpty());
        assertTrue(snap.waitlistedLearners().isEmpty());
    }

    @Test
    void removesIneligibleHeadAndPromotesNextEligibleLearner() {
        EnrollmentService queueing = serviceWithCapacity(1);
        queueing.enroll(L1); // enrolled (only seat)
        queueing.enroll(L2); // queue: L2
        queueing.enroll(L3); // queue: L2, L3
        registry.removeCompletion(L2, "ALG101"); // L2 regresses while waiting

        EnrollmentResult result = queueing.drop(L1);
        assertEquals(EnrollmentOutcome.DROPPED_AND_PROMOTED, result.outcome());
        assertEquals(L3, result.promotedLearnerId());

        EnrollmentSnapshot snap = queueing.snapshot();
        assertEquals(List.of(L3), snap.enrolledLearners());
        assertTrue(snap.waitlistedLearners().isEmpty(), "L2 must be permanently removed");
    }

    @Test
    void eligibilityUpdatePreservesOriginalQueuePosition() {
        EnrollmentService queueing = serviceWithCapacity(1);
        queueing.enroll(L1); // only seat
        queueing.enroll(L2); // queue: L2
        queueing.enroll(L3); // queue: L2, L3
        registry.removeCompletion(L2, "ALG101");
        // L2 becomes eligible again *before* a seat opens: position preserved.
        registry.recordCompletion(L2, "ALG101");

        EnrollmentResult result = queueing.drop(L1);
        assertEquals(L2, result.promotedLearnerId(), "L2 keeps its original FIFO position");
        assertEquals(List.of(L2), queueing.snapshot().enrolledLearners());
        assertEquals(List.of(L3), queueing.snapshot().waitlistedLearners());
    }

    @Test
    void removedForIneligibilityDoesNotRestoreQueuePosition() {
        EnrollmentService queueing = serviceWithCapacity(1);
        queueing.enroll(L1); // only seat
        queueing.enroll(L2); // queue: L2
        queueing.enroll(L3); // queue: L2, L3
        registry.removeCompletion(L2, "ALG101");
        queueing.drop(L1); // L2 removed, L3 promoted

        // L2 completes the prerequisite again and re-requests while full.
        registry.recordCompletion(L2, "ALG101");
        assertEquals(EnrollmentOutcome.WAITLISTED, queueing.enroll(L2).outcome());
        assertEquals(List.of(L3), queueing.snapshot().enrolledLearners());
        assertEquals(List.of(L2), queueing.snapshot().waitlistedLearners(), "re-request goes to the tail");
    }

    @Test
    void seatStaysVacantWhenNoEligibleCandidateRemains() {
        EnrollmentService queueing = serviceWithCapacity(1);
        queueing.enroll(L1); // only seat
        queueing.enroll(L2); // queue: L2
        registry.removeCompletion(L2, "ALG101");

        EnrollmentResult result = queueing.drop(L1);
        assertEquals(EnrollmentOutcome.DROPPED, result.outcome());
        assertNull(result.promotedLearnerId());

        EnrollmentSnapshot snap = queueing.snapshot();
        assertTrue(snap.enrolledLearners().isEmpty(), "no eligible candidate");
        assertTrue(snap.waitlistedLearners().isEmpty(), "ineligible learner removed");
        assertEquals(1, snap.availableSeats(), "seat stays vacant until a new eligible request");
    }

    @Test
    void eligibilityChangeNeverRevokesExistingEnrollment() {
        service.enroll(L1);
        service.enroll(L2);
        registry.removeCompletion(L1, "ALG101"); // regression after enrollment

        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(List.of(L1, L2), snap.enrolledLearners(), "enrollment is not revoked");
    }

    // --- AC5: invalid requests and duplicate/unknown/repeated drops ----------

    @Test
    void nullOrBlankIdsReturnInvalidRequestWithoutMutation() {
        assertEquals(EnrollmentOutcome.INVALID_REQUEST, service.enroll(null).outcome());
        assertEquals(EnrollmentOutcome.INVALID_REQUEST, service.enroll("   ").outcome());
        assertEquals(EnrollmentOutcome.INVALID_REQUEST, service.drop(null).outcome());
        assertEquals(EnrollmentOutcome.INVALID_REQUEST, service.drop("  ").outcome());
        EnrollmentSnapshot snap = service.snapshot();
        assertTrue(snap.enrolledLearners().isEmpty());
        assertTrue(snap.waitlistedLearners().isEmpty());
    }

    @Test
    void unknownDropReturnsNotEnrolledWithoutMutation() {
        service.enroll(L1);
        service.enroll(L2);

        assertEquals(EnrollmentOutcome.NOT_ENROLLED, service.drop(L3).outcome());
        assertEquals(List.of(L1, L2), service.snapshot().enrolledLearners());
    }

    @Test
    void repeatedDropReturnsNotEnrolledAndDoesNotPromoteTwice() {
        service.enroll(L1);
        service.enroll(L2);
        service.enroll(L3); // queue: L3

        assertEquals(EnrollmentOutcome.DROPPED_AND_PROMOTED, service.drop(L1).outcome());
        assertEquals(EnrollmentOutcome.NOT_ENROLLED, service.drop(L1).outcome());

        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(List.of(L2, L3), snap.enrolledLearners(), "second drop must not change state");
        assertTrue(snap.waitlistedLearners().isEmpty());
    }

    // --- Waitlist cancellation ----------------------------------------------

    @Test
    void dropOnWaitlistedLearnerCancelsQueueEntryOnly() {
        service.enroll(L1);
        service.enroll(L2);
        service.enroll(L3); // queue: L3

        assertEquals(EnrollmentOutcome.WAITLIST_CANCELLED, service.drop(L3).outcome());
        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(List.of(L1, L2), snap.enrolledLearners(), "capacity unaffected");
        assertTrue(snap.waitlistedLearners().isEmpty());
        assertEquals(0, snap.availableSeats());
    }

    @Test
    void cancelledWaitlistLearnerMayReRequest() {
        service.enroll(L1);
        service.enroll(L2);
        service.enroll(L3);
        service.drop(L3); // cancel

        assertEquals(EnrollmentOutcome.WAITLISTED, service.enroll(L3).outcome());
        assertEquals(List.of(L3), service.snapshot().waitlistedLearners());
    }

    // --- Re-enrollment after drop -------------------------------------------

    @Test
    void learnerMayReEnrollAfterSuccessfulDrop() {
        service.enroll(L1);
        service.drop(L1);

        assertEquals(EnrollmentOutcome.ENROLLED, service.enroll(L1).outcome());
        assertEquals(List.of(L1), service.snapshot().enrolledLearners());
    }

    // --- Boundary normalization and case sensitivity ------------------------

    @Test
    void learnerIdsAreTrimmedAtTheBoundary() {
        assertEquals(EnrollmentOutcome.ENROLLED, service.enroll("  L1  ").outcome());
        assertEquals(List.of("L1"), service.snapshot().enrolledLearners(),
                "trimmed ID is the stored identity");
        assertEquals(EnrollmentOutcome.ALREADY_ENROLLED, service.enroll("L1").outcome(),
                "trimmed and untrimmed requests are the same learner");

        service.enroll(L2);
        assertEquals(EnrollmentOutcome.DROPPED, service.drop(" L1 ").outcome(),
                "drop also trims");
        assertEquals(List.of(L2), service.snapshot().enrolledLearners());
    }

    @Test
    void learnerIdsAreCaseSensitive() {
        registry.recordCompletion("l1", "ALG101");
        service.enroll(L1);

        assertEquals(EnrollmentOutcome.ENROLLED, service.enroll("l1").outcome(),
                "\"l1\" is a different learner from \"L1\"");
        assertEquals(List.of(L1, "l1"), service.snapshot().enrolledLearners());
    }

    // --- Offerings without prerequisites ------------------------------------

    @Test
    void offeringWithoutPrerequisitesAcceptsUnrecordedLearners() {
        EnrollmentService open = new EnrollmentService(new CourseOffering("OPEN", 1, Set.of()), registry);
        assertEquals(EnrollmentOutcome.ENROLLED, open.enroll("NEVER-RECORDED").outcome(),
                "empty requirement set is met by any learner");
    }

    @Test
    void ineligibleLearnerIsNotQueuedEvenWhenFull() {
        service.enroll(L1);
        service.enroll(L2);
        registry.removeCompletion(L3, "ALG101");

        assertEquals(EnrollmentOutcome.PREREQUISITE_NOT_MET, service.enroll(L3).outcome());
        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(List.of(L1, L2), snap.enrolledLearners(), "no mutation");
        assertTrue(snap.waitlistedLearners().isEmpty(), "ineligible learner never queued");
    }

    // --- Multi-seat and queue-position scenarios ----------------------------

    @Test
    void multipleDropsPromoteInFifoOrderAcrossSeats() {
        registry.recordCompletion("L6", "ALG101"); // shared registry seeds L1..L5 only
        EnrollmentService three = serviceWithCapacity(3);
        three.enroll(L1);
        three.enroll(L2);
        three.enroll(L3);
        three.enroll(L4);
        three.enroll(L5);
        three.enroll("L6"); // queue: L4, L5, L6

        assertEquals(L4, three.drop(L1).promotedLearnerId());
        assertEquals(L5, three.drop(L2).promotedLearnerId());
        assertEquals("L6", three.drop(L3).promotedLearnerId());

        EnrollmentSnapshot snap = three.snapshot();
        assertEquals(List.of(L4, L5, "L6"), snap.enrolledLearners());
        assertTrue(snap.waitlistedLearners().isEmpty());
        assertEquals(0, snap.availableSeats());
    }

    @Test
    void cancellingMiddleOfQueuePreservesRelativeOrder() {
        EnrollmentService one = serviceWithCapacity(1);
        one.enroll(L1);
        one.enroll(L2);
        one.enroll(L3);
        one.enroll(L4); // queue: L2, L3, L4

        assertEquals(EnrollmentOutcome.WAITLIST_CANCELLED, one.drop(L3).outcome());
        assertEquals(List.of(L2, L4), one.snapshot().waitlistedLearners(),
                "remaining entries keep relative order");

        assertEquals(L2, one.drop(L1).promotedLearnerId());
        assertEquals(List.of(L4), one.snapshot().waitlistedLearners());
    }

    @Test
    void cancelledWaitlistedLearnerCanTakeAFreedSeatDirectly() {
        EnrollmentService one = serviceWithCapacity(1);
        one.enroll(L1);
        one.enroll(L2); // queue: L2
        one.drop(L2);   // cancel queue entry
        one.drop(L1);   // seat freed, queue empty -> vacant

        assertEquals(EnrollmentOutcome.ENROLLED, one.enroll(L2).outcome(),
                "learner takes the vacant seat instead of re-queueing");
        assertEquals(List.of(L2), one.snapshot().enrolledLearners());
    }

    // --- Failure and accessor behavior --------------------------------------

    @Test
    void registryFailureDuringEnrollPropagatesWithoutMutation() {
        FlakyRegistry flaky = new FlakyRegistry(registry);
        EnrollmentService failing =
                new EnrollmentService(new CourseOffering("CS101", 2, PREREQ), flaky);
        flaky.fail = true;

        assertThrows(IllegalStateException.class, () -> failing.enroll(L1));
        EnrollmentSnapshot snap = failing.snapshot();
        assertTrue(snap.enrolledLearners().isEmpty(), "no partial enrollment");
        assertTrue(snap.waitlistedLearners().isEmpty(), "no queue entry");
    }

    @Test
    void offeringAccessorReturnsTheConfiguredOffering() {
        CourseOffering offering = new CourseOffering("CS101", 2, PREREQ);
        EnrollmentService configured = new EnrollmentService(offering, registry);

        assertEquals(offering, configured.offering());
        assertEquals(2, configured.offering().capacity());
        assertEquals(PREREQ, configured.offering().requiredPrerequisites());
    }

    // --- Snapshots and offering validation ----------------------------------

    @Test
    void snapshotIsDefensivelyImmutable() {
        service.enroll(L1);
        EnrollmentSnapshot snap = service.snapshot();

        assertThrows(UnsupportedOperationException.class, () -> snap.enrolledLearners().add("L9"));
        assertThrows(UnsupportedOperationException.class, () -> snap.waitlistedLearners().add("L9"));
        assertFalse(service.snapshot().enrolledLearners().contains("L9"));
    }

    @Test
    void offeringRejectsNonPositiveCapacityAndBlankId() {
        assertThrows(IllegalArgumentException.class, () -> new CourseOffering("CS101", 0, PREREQ));
        assertThrows(IllegalArgumentException.class, () -> new CourseOffering("CS101", -1, PREREQ));
        assertThrows(IllegalArgumentException.class, () -> new CourseOffering(" ", 1, PREREQ));
        assertThrows(IllegalArgumentException.class, () -> new CourseOffering(null, 1, PREREQ));
    }

    // --- Lookup failure during promotion ------------------------------------

    @Test
    void registryFailureDuringPromotionLeavesCandidateQueuedAndSeatOpen() {
        FlakyRegistry flaky = new FlakyRegistry(registry);
        EnrollmentService failing = new EnrollmentService(new CourseOffering("CS101", 2, PREREQ), flaky);
        failing.enroll(L1);
        failing.enroll(L2);
        failing.enroll(L3); // queue: L3

        flaky.fail = true; // lookup starts failing after learners are placed
        assertThrows(IllegalStateException.class, () -> failing.drop(L1));

        EnrollmentSnapshot snap = failing.snapshot();
        assertEquals(List.of(L2), snap.enrolledLearners(), "drop of L1 remains applied");
        assertEquals(List.of(L3), snap.waitlistedLearners(), "candidate stays at head");
        assertEquals(1, snap.availableSeats(), "seat stays open; caller saw the error");
    }

    /** Delegating registry whose lookups can be made to fail on demand. */
    private static final class FlakyRegistry implements PrerequisiteRegistry {
        private final InMemoryPrerequisiteRegistry delegate;
        volatile boolean fail;

        FlakyRegistry(InMemoryPrerequisiteRegistry delegate) {
            this.delegate = delegate;
        }

        @Override
        public boolean meetsPrerequisites(String learnerId, Set<String> requiredPrerequisites) {
            if (fail) {
                throw new IllegalStateException("prerequisite lookup unavailable");
            }
            return delegate.meetsPrerequisites(learnerId, requiredPrerequisites);
        }
    }
}
