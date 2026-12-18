package registration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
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

    // --- Capacity boundary: generic over any positive capacity --------------

    @Test
    void capacityIsGenericBeyondTheDemoSizeWithFifoPromotion() {
        // Capacity-boundary test, NOT a performance benchmark: proves the
        // service enforces generic capacity management for any positive
        // capacity — the demo's 2-seat offering is a configuration choice,
        // not a design assumption. Eligibility and FIFO remain fixed policies.
        List<String> learners = new ArrayList<>();
        for (int i = 1; i <= 32; i++) {
            String id = String.format("L%02d", i); // zero-padded: no clash with L1..L5
            learners.add(id);
            registry.recordCompletion(id, "ALG101");
        }
        EnrollmentService large = serviceWithCapacity(30);

        for (int i = 0; i < 30; i++) {
            assertEquals(EnrollmentOutcome.ENROLLED, large.enroll(learners.get(i)).outcome(),
                    "the first 30 learners take the seats");
        }
        assertEquals(EnrollmentOutcome.WAITLISTED, large.enroll(learners.get(30)).outcome(),
                "learner 31 queues");
        assertEquals(EnrollmentOutcome.WAITLISTED, large.enroll(learners.get(31)).outcome(),
                "learner 32 queues");

        // Snapshot BEFORE promotion.
        EnrollmentSnapshot full = large.snapshot();
        assertEquals(30, full.enrolledLearners().size(), "capacity filled exactly");
        assertEquals(0, full.availableSeats());
        assertEquals(List.of(learners.get(30), learners.get(31)), full.waitlistedLearners(),
                "queue holds the two latecomers in FIFO arrival order");

        // Promotion: the freed seat goes to the EARLIEST queued learner.
        assertEquals(learners.get(30), large.drop(learners.get(0)).promotedLearnerId(),
                "the earliest queued learner (L31) is promoted, not the most recent");

        // Snapshot AFTER promotion.
        EnrollmentSnapshot promoted = large.snapshot();
        assertEquals(30, promoted.enrolledLearners().size(), "seat refilled, never exceeded");
        assertEquals(0, promoted.availableSeats());
        assertEquals(List.of(learners.get(31)), promoted.waitlistedLearners(),
                "remaining queued learner keeps position");
        assertFalse(promoted.enrolledLearners().contains(learners.get(0)), "dropper removed");
        assertEquals(learners.get(30), promoted.enrolledLearners().get(29),
                "promoted learner joins at the tail of the enrolled list");

        // A second drop drains the last queued learner as well.
        assertEquals(learners.get(31), large.drop(learners.get(1)).promotedLearnerId(),
                "FIFO continues with the next queued learner");
        EnrollmentSnapshot drained = large.snapshot();
        assertTrue(drained.waitlistedLearners().isEmpty(), "queue fully drained");
        assertEquals(30, drained.enrolledLearners().size(), "capacity still enforced");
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

    // --- Failure recovery: open seat with non-empty queue (F2) ---------------

    @Test
    void openSeatAfterFailedPromotionIsFilledFromQueueBeforeNewcomers() {
        FlakyRegistry flaky = new FlakyRegistry(registry);
        EnrollmentService recovering = new EnrollmentService(new CourseOffering("CS101", 2, PREREQ), flaky);
        recovering.enroll(L1);
        recovering.enroll(L2);
        recovering.enroll(L3); // queue: L3
        recovering.enroll(L4); // queue: L3, L4

        flaky.fail = true;
        assertThrows(IllegalStateException.class, () -> recovering.drop(L1));
        // Anomalous state: enrolled [L2], queue [L3, L4], one seat open.
        flaky.fail = false; // registry recovers

        assertEquals(EnrollmentOutcome.ALREADY_WAITLISTED, recovering.enroll(L3).outcome(),
                "queued head keeps its place (duplicate check precedes self-heal)");
        assertEquals(EnrollmentOutcome.WAITLISTED, recovering.enroll(L5).outcome(),
                "newcomer must not take the open seat ahead of the queue");

        EnrollmentSnapshot snap = recovering.snapshot();
        assertEquals(List.of(L2, L3), snap.enrolledLearners(),
                "queue head promoted into the open seat");
        assertEquals(List.of(L4, L5), snap.waitlistedLearners(),
                "FIFO order preserved for the remainder");
    }

    @Test
    void openSeatIsTakenByNewcomerOnlyAfterQueueDrainedOfIneligibleHeads() {
        FlakyRegistry flaky = new FlakyRegistry(registry);
        EnrollmentService recovering = new EnrollmentService(new CourseOffering("CS101", 2, PREREQ), flaky);
        recovering.enroll(L1);
        recovering.enroll(L2);
        recovering.enroll(L3); // queue: L3

        registry.removeCompletion(L3, "ALG101"); // head will be ineligible
        flaky.fail = true;
        assertThrows(IllegalStateException.class, () -> recovering.drop(L1));
        flaky.fail = false;

        // Self-heal removes the ineligible head, then the newcomer may take
        // the genuinely vacant seat.
        assertEquals(EnrollmentOutcome.ENROLLED, recovering.enroll(L4).outcome(),
                "ineligible head removed first, seat then open to an eligible newcomer");
        EnrollmentSnapshot snap = recovering.snapshot();
        assertEquals(List.of(L2, L4), snap.enrolledLearners());
        assertTrue(snap.waitlistedLearners().isEmpty(), "ineligible head permanently removed");
    }

    // --- Failure recovery with MULTIPLE accumulated vacancies (F-01) --------

    @Test
    void twoVacanciesFromFailedDropsAreBothFilledFromQueueBeforeANewcomer() {
        // Two failed lookups leave two seats open behind queue [L3, L4]. The
        // self-heal must drain BOTH vacancies from the queue before the
        // newcomer is evaluated — the external review's F-01 repro.
        FlakyRegistry flaky = new FlakyRegistry(registry);
        EnrollmentService recovering = new EnrollmentService(new CourseOffering("CS101", 2, PREREQ), flaky);
        recovering.enroll(L1);
        recovering.enroll(L2);
        recovering.enroll(L3); // queue: L3
        recovering.enroll(L4); // queue: L3, L4

        flaky.fail = true;
        assertThrows(IllegalStateException.class, () -> recovering.drop(L1));
        assertThrows(IllegalStateException.class, () -> recovering.drop(L2));
        // Anomalous state: enrolled [], queue [L3, L4], two seats open.
        flaky.fail = false;

        assertEquals(EnrollmentOutcome.WAITLISTED, recovering.enroll(L5).outcome(),
                "both open seats belong to the older queued learners, not the newcomer");
        EnrollmentSnapshot snap = recovering.snapshot();
        assertEquals(List.of(L3, L4), snap.enrolledLearners(),
                "both vacancies drained in FIFO order before the newcomer is admitted");
        assertEquals(List.of(L5), snap.waitlistedLearners(),
                "newcomer waits at the tail");
    }

    @Test
    void dropDrainsAnAccumulatedBacklogNotJustTheSeatItFrees() {
        // One seat already sits open from an earlier failed lookup; this drop
        // frees a second. The drain must fill BOTH from the backlog.
        FlakyRegistry flaky = new FlakyRegistry(registry);
        EnrollmentService recovering = new EnrollmentService(new CourseOffering("CS101", 2, PREREQ), flaky);
        recovering.enroll(L1);
        recovering.enroll(L2);
        recovering.enroll(L3); // queue: L3
        recovering.enroll(L4); // queue: L3, L4

        flaky.fail = true;
        assertThrows(IllegalStateException.class, () -> recovering.drop(L1));
        // Anomalous state: enrolled [L2], queue [L3, L4], one seat open.
        flaky.fail = false;

        EnrollmentResult second = recovering.drop(L2);
        assertEquals(EnrollmentOutcome.DROPPED_AND_PROMOTED, second.outcome());
        assertEquals(L3, second.promotedLearnerId(),
                "result reports the first (FIFO) promoted learner");

        EnrollmentSnapshot snap = recovering.snapshot();
        assertEquals(List.of(L3, L4), snap.enrolledLearners(),
                "the pre-existing vacancy is drained too, not only the seat this drop freed");
        assertTrue(snap.waitlistedLearners().isEmpty(), "backlog fully drained");
        assertEquals(0, snap.availableSeats());
    }

    // --- Normalization parity: padded offering requirement (review 2 F-01) ---

    @Test
    void paddedOfferingRequirementMatchesCanonicalCompletion() {
        // The offering strips required prerequisite IDs at construction and
        // the registry strips them when storing completions, so a padded
        // configuration recognizes the canonical completion. Before both
        // boundaries normalized, " ALG101 " could never match "ALG101" and
        // the learner was wrongly judged ineligible.
        EnrollmentService padded = new EnrollmentService(
                new CourseOffering("CS101", 1, Set.of(" ALG101 ")), registry);

        assertEquals(EnrollmentOutcome.ENROLLED, padded.enroll(L1).outcome(),
                "requirement ' ALG101 ' must match completion 'ALG101'");
    }

    // --- Partial progress committed on a later lookup throw (review 2 F-05) --

    @Test
    void partialPromotionProgressRemainsCommittedWhenALaterLookupThrows() {
        // The promotion walk is NOT transactional: promotions completed before
        // a throwing lookup stay applied. Two vacancies accumulate, then the
        // self-heal promotes the first candidate and fails on the second.
        FailsForLearnerRegistry selective = new FailsForLearnerRegistry(registry);
        EnrollmentService recovering =
                new EnrollmentService(new CourseOffering("CS101", 2, PREREQ), selective);
        recovering.enroll(L1);
        recovering.enroll(L2);
        recovering.enroll(L3); // queue: L3
        recovering.enroll(L4); // queue: L3, L4

        selective.failAll = true;
        assertThrows(IllegalStateException.class, () -> recovering.drop(L1));
        assertThrows(IllegalStateException.class, () -> recovering.drop(L2));
        // Anomalous state: enrolled [], queue [L3, L4], two seats open. Now
        // only L4's lookups fail — L3's promotion must still succeed first.
        selective.failAll = false;
        selective.failFor = L4;

        assertThrows(IllegalStateException.class, () -> recovering.enroll(L5),
                "the self-heal's failing lookup propagates to the caller");

        EnrollmentSnapshot snap = recovering.snapshot();
        assertEquals(List.of(L3), snap.enrolledLearners(),
                "the promotion completed before the throw stays committed");
        assertEquals(List.of(L4), snap.waitlistedLearners(),
                "the failing candidate stays at the head of the queue");
        assertEquals(1, snap.availableSeats(),
                "the seat the failing candidate would have taken stays open");
        assertTrue(!snap.enrolledLearners().contains(L5)
                        && !snap.waitlistedLearners().contains(L5),
                "the caller mutated nothing: exception before its seat decision");
    }

    // --- Boundary Unicode behavior (F7/D4) ----------------------------------

    @Test
    void unicodeWhitespaceOnlyIdsAreRejectedLikeAsciiBlanks() {
        // strip() removes U+3000 (ideographic space) and U+0085, matching the
        // isBlank() semantics used by CourseOffering and the registry.
        assertEquals(EnrollmentOutcome.INVALID_REQUEST, service.enroll("\u3000").outcome(),
                "Unicode whitespace-only ID is blank at the service boundary");
        assertEquals(EnrollmentOutcome.INVALID_REQUEST, service.drop("\u3000").outcome());
        EnrollmentSnapshot snap = service.snapshot();
        assertTrue(snap.enrolledLearners().isEmpty());
        assertTrue(snap.waitlistedLearners().isEmpty());
    }

    @Test
    void nonBreakingSpacePrefixedIdIsADistinctLearnerCharacterization() {
        // U+00A0 is NOT Java whitespace: not stripped, not blank — a distinct
        // identity at every boundary. Pinned so a future strip()/isBlank()
        // change is a conscious decision, not an accident.
        registry.recordCompletion("\u00A0L1", "ALG101");
        assertEquals(EnrollmentOutcome.ENROLLED, service.enroll("\u00A0L1").outcome());
        assertEquals(EnrollmentOutcome.ENROLLED, service.enroll(L1).outcome());
        assertEquals(List.of("\u00A0L1", L1), service.snapshot().enrolledLearners(),
                "NBSP-prefixed ID and plain ID are different learners");
    }

    // --- Multiple ineligible heads in one traversal --------------------------

    @Test
    void multipleConsecutiveIneligibleHeadsAreRemovedInOneTraversal() {
        EnrollmentService one = serviceWithCapacity(1);
        one.enroll(L1); // only seat
        one.enroll(L2);
        one.enroll(L3);
        one.enroll(L4); // queue: L2, L3, L4
        registry.removeCompletion(L2, "ALG101");
        registry.removeCompletion(L3, "ALG101");

        EnrollmentResult result = one.drop(L1);
        assertEquals(EnrollmentOutcome.DROPPED_AND_PROMOTED, result.outcome());
        assertEquals(L4, result.promotedLearnerId(), "walks past two ineligible heads");

        EnrollmentSnapshot snap = one.snapshot();
        assertEquals(List.of(L4), snap.enrolledLearners());
        assertTrue(snap.waitlistedLearners().isEmpty(), "both ineligible heads removed");
    }

    // --- Check ordering: duplicate before eligibility ------------------------

    @Test
    void duplicateCheckPrecedesEligibilityCheckForLapsedWaitlistedLearner() {
        service.enroll(L1);
        service.enroll(L2);
        service.enroll(L3); // queue: L3
        registry.removeCompletion(L3, "ALG101"); // lapses while queued

        assertEquals(EnrollmentOutcome.ALREADY_WAITLISTED, service.enroll(L3).outcome(),
                "duplicate short-circuit runs before the eligibility check");
        assertEquals(List.of(L3), service.snapshot().waitlistedLearners(),
                "queue entry preserved, not converted to PREREQUISITE_NOT_MET");
    }

    @Test
    void duplicateCheckPrecedesEligibilityLookupEvenWhenRegistryFails() {
        FlakyRegistry flaky = new FlakyRegistry(registry);
        EnrollmentService failing = new EnrollmentService(new CourseOffering("CS101", 2, PREREQ), flaky);
        failing.enroll(L1);
        flaky.fail = true;

        assertEquals(EnrollmentOutcome.ALREADY_ENROLLED, failing.enroll(L1).outcome(),
                "duplicate must short-circuit without consulting the registry");
        assertEquals(EnrollmentOutcome.NOT_ENROLLED, failing.drop("L9").outcome(),
                "unknown drop short-circuits before the promotion lookup too");
    }

    // --- Eligibility is evaluated at enrollment/promotion only ---------------

    @Test
    void dropOfIneligibleEnrolledLearnerStillDrops() {
        service.enroll(L1);
        service.enroll(L2);
        registry.removeCompletion(L1, "ALG101"); // regression after enrollment

        assertEquals(EnrollmentOutcome.DROPPED, service.drop(L1).outcome(),
                "drop never re-checks eligibility (spec: enrollment/promotion only)");
        assertEquals(List.of(L2), service.snapshot().enrolledLearners());
    }

    @Test
    void cancelOfIneligibleWaitlistedLearnerStillCancels() {
        service.enroll(L1);
        service.enroll(L2);
        service.enroll(L3); // queue: L3
        registry.removeCompletion(L3, "ALG101");

        assertEquals(EnrollmentOutcome.WAITLIST_CANCELLED, service.drop(L3).outcome(),
                "cancellation must not consult eligibility, or an ineligible entry could never leave");
        assertTrue(service.snapshot().waitlistedLearners().isEmpty());
        assertEquals(0, service.snapshot().availableSeats(), "capacity unaffected");
    }

    @Test
    void dropAfterIneligibleRemovalReturnsNotEnrolled() {
        EnrollmentService one = serviceWithCapacity(1);
        one.enroll(L1);
        one.enroll(L2);
        registry.removeCompletion(L2, "ALG101");
        one.drop(L1); // L2 removed as an ineligible head

        assertEquals(EnrollmentOutcome.NOT_ENROLLED, one.drop(L2).outcome(),
                "learner removed during promotion is unknown to the service now");
        assertTrue(one.snapshot().waitlistedLearners().isEmpty());
    }

    // --- Hardening: reentering registry (D3) --------------------------------

    @Test
    void reenteringRegistryCannotPushEnrolledPastCapacity() {
        // Exotic but unfenced: a registry that calls back into the service
        // during the promotion lookup (the intrinsic lock is reentrant, so the
        // callback succeeds). The capacity re-check after the external lookup
        // must keep the invariant even then.
        registry.recordCompletion("L9", "ALG101");
        ReentrantRegistry reentrant = new ReentrantRegistry(registry);
        EnrollmentService service = new EnrollmentService(new CourseOffering("CS101", 2, PREREQ), reentrant);
        service.enroll(L1);
        service.enroll(L2);
        service.enroll(L3); // queue: L3
        reentrant.service = service; // armed only now: seeding lookups are plain

        service.drop(L1); // lookup reenters the service exactly once

        EnrollmentSnapshot snap = service.snapshot();
        assertTrue(snap.enrolledCount() <= 2,
                "capacity must hold against a reentering registry: " + snap);
        assertEquals(List.of(L2, L3), snap.enrolledLearners(),
                "inner self-heal promoted L3; the outer walk must not add a fourth");
        assertEquals(List.of("L9"), snap.waitlistedLearners(),
                "reentrant newcomer restored to the queue, never lost");
        for (String id : snap.enrolledLearners()) {
            assertTrue(!snap.waitlistedLearners().contains(id), "no dual membership: " + id);
        }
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

    /**
     * Delegating registry that can fail every lookup or — once armed — the
     * lookups of one specific learner, needed to make a multi-seat promotion
     * walk fail on a <em>later</em> candidate after an earlier one already
     * succeeded.
     */
    private static final class FailsForLearnerRegistry implements PrerequisiteRegistry {
        private final InMemoryPrerequisiteRegistry delegate;
        volatile boolean failAll;
        volatile String failFor;

        FailsForLearnerRegistry(InMemoryPrerequisiteRegistry delegate) {
            this.delegate = delegate;
        }

        @Override
        public boolean meetsPrerequisites(String learnerId, Set<String> requiredPrerequisites) {
            if (failAll || learnerId.equals(failFor)) {
                throw new IllegalStateException("prerequisite lookup unavailable for " + learnerId);
            }
            return delegate.meetsPrerequisites(learnerId, requiredPrerequisites);
        }
    }

    /**
     * Registry that reenters the service from inside the first promotion-time
     * lookup (single-shot), modeling the exotic misbehaving implementation the
     * capacity re-check hardens against.
     */
    private static final class ReentrantRegistry implements PrerequisiteRegistry {
        private final InMemoryPrerequisiteRegistry delegate;
        volatile EnrollmentService service;
        boolean reentered;

        ReentrantRegistry(InMemoryPrerequisiteRegistry delegate) {
            this.delegate = delegate;
        }

        @Override
        public boolean meetsPrerequisites(String learnerId, Set<String> requiredPrerequisites) {
            if (service != null && !reentered) {
                reentered = true;
                service.enroll("L9"); // same thread: the reentrant lock admits it
            }
            return delegate.meetsPrerequisites(learnerId, requiredPrerequisites);
        }
    }
}
