package registration;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Dependency-free acceptance runner: compiles with plain {@code javac} (no
 * third-party test framework) and executes focused checks covering every
 * acceptance criterion. Exits non-zero on the first failure.
 *
 * <p>Run via {@code ./scripts/acceptance.sh}.</p>
 */
public final class AcceptanceSelfTest {

    private static final Set<String> PREREQ = Set.of("ALG101");
    private static int passed = 0;

    public static void main(String[] args) throws Exception {
        check("available capacity", AcceptanceSelfTest::availableCapacity);
        check("full capacity and waitlist", AcceptanceSelfTest::fullCapacityAndWaitlist);
        check("duplicate requests", AcceptanceSelfTest::duplicateRequests);
        check("FIFO promotion", AcceptanceSelfTest::fifoPromotion);
        check("skip newly ineligible queue head", AcceptanceSelfTest::skipIneligibleHead);
        check("eligibility update preserves queue position", AcceptanceSelfTest::eligibilityUpdatePreservesPosition);
        check("removed learner re-requests at tail", AcceptanceSelfTest::removedLearnerRerequestsAtTail);
        check("prerequisite failure", AcceptanceSelfTest::prerequisiteFailure);
        check("invalid and repeated drops", AcceptanceSelfTest::invalidAndRepeatedDrops);
        check("waitlist cancellation", AcceptanceSelfTest::waitlistCancellation);
        check("concurrent capacity and uniqueness", AcceptanceSelfTest::concurrentCapacityAndUniqueness);
        check("concurrent duplicate requests", AcceptanceSelfTest::concurrentDuplicateRequests);
        check("learner IDs trimmed and case-sensitive", AcceptanceSelfTest::idsTrimmedAndCaseSensitive);
        check("multi-seat promotion chain", AcceptanceSelfTest::multiSeatPromotionChain);
        check("mid-queue cancellation preserves order", AcceptanceSelfTest::midQueueCancellation);
        check("CLI demo smoke", AcceptanceSelfTest::cliDemoSmoke);
        check("seat stays vacant when none eligible", AcceptanceSelfTest::vacantSeatWhenNoneEligible);
        check("registry failure during promotion", AcceptanceSelfTest::registryFailureDuringPromotion);
        check("concurrent drops promote exactly once", AcceptanceSelfTest::concurrentDropsPromoteExactlyOnce);
        check("snapshot immutability", AcceptanceSelfTest::snapshotIsImmutable);
        check("offering without prerequisites", AcceptanceSelfTest::offeringWithoutPrerequisites);
        System.out.println("PASS: " + passed + " acceptance checks.");
    }

    // --- checks -------------------------------------------------------------

    private static void availableCapacity() {
        EnrollmentService service = service(2);
        assertEquals(EnrollmentOutcome.ENROLLED, service.enroll("L1").outcome(), "first seat");
        assertEquals(EnrollmentOutcome.ENROLLED, service.enroll("L2").outcome(), "second seat");
        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(2, snap.enrolledCount(), "both seats taken");
        assertEquals(0, snap.availableSeats(), "no seats left");
        assertTrue(snap.waitlistedLearners().isEmpty(), "nobody waitlisted");
    }

    private static void fullCapacityAndWaitlist() {
        EnrollmentService service = service(2);
        service.enroll("L1");
        service.enroll("L2");
        assertEquals(EnrollmentOutcome.WAITLISTED, service.enroll("L3").outcome(), "full offering");
        assertEquals(List.of("L3"), service.snapshot().waitlistedLearners(), "FIFO tail append");
    }

    private static void duplicateRequests() {
        EnrollmentService service = service(2);
        service.enroll("L1");
        service.enroll("L2");
        service.enroll("L3");
        assertEquals(EnrollmentOutcome.ALREADY_ENROLLED, service.enroll("L1").outcome(), "duplicate enroll");
        assertEquals(EnrollmentOutcome.ALREADY_WAITLISTED, service.enroll("L3").outcome(), "duplicate waitlist");
        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(2, snap.enrolledCount(), "state unchanged");
        assertEquals(List.of("L3"), snap.waitlistedLearners(), "no duplicate queue entry");
    }

    private static void fifoPromotion() {
        EnrollmentService service = service(2);
        service.enroll("L1");
        service.enroll("L2");
        service.enroll("L3");
        service.enroll("L4");
        service.enroll("L5"); // queue: L3, L4, L5

        EnrollmentResult first = service.drop("L1");
        assertEquals(EnrollmentOutcome.DROPPED_AND_PROMOTED, first.outcome(), "promotion on drop");
        assertEquals("L3", first.promotedLearnerId(), "earliest waitlisted promoted");
        EnrollmentResult second = service.drop("L2");
        assertEquals("L4", second.promotedLearnerId(), "next in FIFO order");
        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(List.of("L3", "L4"), snap.enrolledLearners(), "enrollment order");
        assertEquals(List.of("L5"), snap.waitlistedLearners(), "order preserved");
    }

    private static void skipIneligibleHead() {
        InMemoryPrerequisiteRegistry registry = registry("L1", "L2", "L3");
        EnrollmentService service = service(registry, 1);
        service.enroll("L1"); // only seat
        service.enroll("L2"); // queue: L2
        service.enroll("L3"); // queue: L2, L3
        registry.removeCompletion("L2", "ALG101"); // head regresses while waiting

        EnrollmentResult result = service.drop("L1");
        assertEquals(EnrollmentOutcome.DROPPED_AND_PROMOTED, result.outcome(), "still promotes");
        assertEquals("L3", result.promotedLearnerId(), "ineligible head skipped");
        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(List.of("L3"), snap.enrolledLearners(), "eligible learner promoted");
        assertTrue(snap.waitlistedLearners().isEmpty(), "ineligible learner permanently removed");
    }

    private static void eligibilityUpdatePreservesPosition() {
        InMemoryPrerequisiteRegistry registry = registry("L1", "L2", "L3");
        EnrollmentService service = service(registry, 1);
        service.enroll("L1"); // only seat
        service.enroll("L2"); // queue: L2
        service.enroll("L3"); // queue: L2, L3
        registry.removeCompletion("L2", "ALG101");
        registry.recordCompletion("L2", "ALG101"); // eligible again before seat opens

        EnrollmentResult result = service.drop("L1");
        assertEquals("L2", result.promotedLearnerId(), "original position preserved");
        assertEquals(List.of("L3"), service.snapshot().waitlistedLearners(), "L3 unchanged");
    }

    private static void removedLearnerRerequestsAtTail() {
        InMemoryPrerequisiteRegistry registry = registry("L1", "L2", "L3");
        EnrollmentService service = service(registry, 1);
        service.enroll("L1"); // only seat
        service.enroll("L2"); // queue: L2
        service.enroll("L3"); // queue: L2, L3
        registry.removeCompletion("L2", "ALG101");
        service.drop("L1"); // L2 removed, L3 promoted

        registry.recordCompletion("L2", "ALG101"); // completes prereq again
        assertEquals(EnrollmentOutcome.WAITLISTED, service.enroll("L2").outcome(), "must re-request");
        assertEquals(List.of("L2"), service.snapshot().waitlistedLearners(), "new request at the tail");
        assertEquals(List.of("L3"), service.snapshot().enrolledLearners(), "no position restored");
    }

    private static void prerequisiteFailure() {
        InMemoryPrerequisiteRegistry registry = registry("L1", "L2");
        EnrollmentService service = service(registry, 2);
        assertEquals(EnrollmentOutcome.PREREQUISITE_NOT_MET, service.enroll("L9").outcome(),
                "unknown learner lacks prerequisite");
        registry.recordCompletion("L1", "ALG101");
        registry.recordCompletion("L2", "ALG101");
        service.enroll("L1");
        service.enroll("L2");
        assertEquals(EnrollmentOutcome.PREREQUISITE_NOT_MET, service.enroll("L9").outcome(),
                "full offering but eligibility checked first");
        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(2, snap.enrolledCount(), "no mutation");
        assertTrue(snap.waitlistedLearners().isEmpty(), "ineligible learner not queued");
    }

    private static void invalidAndRepeatedDrops() {
        EnrollmentService service = service(2);
        service.enroll("L1");
        service.enroll("L2");

        assertEquals(EnrollmentOutcome.INVALID_REQUEST, service.enroll(null).outcome(), "null id");
        assertEquals(EnrollmentOutcome.INVALID_REQUEST, service.enroll("   ").outcome(), "blank id");
        assertEquals(EnrollmentOutcome.INVALID_REQUEST, service.drop(null).outcome(), "null drop");
        assertEquals(EnrollmentOutcome.INVALID_REQUEST, service.drop("   ").outcome(), "blank drop");
        assertEquals(EnrollmentOutcome.NOT_ENROLLED, service.drop("L9").outcome(), "unknown drop");
        assertEquals(EnrollmentOutcome.DROPPED, service.drop("L1").outcome(), "first drop");
        assertEquals(EnrollmentOutcome.NOT_ENROLLED, service.drop("L1").outcome(), "repeated drop");
        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(List.of("L2"), snap.enrolledLearners(), "exactly one seat freed, no corruption");
        assertEquals(1, snap.availableSeats(), "capacity intact");
    }

    private static void waitlistCancellation() {
        EnrollmentService service = service(2);
        service.enroll("L1");
        service.enroll("L2");
        service.enroll("L3"); // queue: L3

        assertEquals(EnrollmentOutcome.WAITLIST_CANCELLED, service.drop("L3").outcome(), "cancel");
        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(2, snap.enrolledCount(), "capacity unaffected");
        assertTrue(snap.waitlistedLearners().isEmpty(), "queue entry removed");
        assertEquals(EnrollmentOutcome.WAITLISTED, service.enroll("L3").outcome(), "may re-request");
    }

    private static void concurrentCapacityAndUniqueness() throws Exception {
        int learners = 64;
        List<String> ids = new ArrayList<>(learners);
        for (int i = 1; i <= learners; i++) {
            ids.add("L" + i);
        }
        InMemoryPrerequisiteRegistry registry = registry(ids.toArray(new String[0]));
        EnrollmentService service = service(registry, 5);

        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<EnrollmentResult>> futures = new ArrayList<>(learners);
            for (String id : ids) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return service.enroll(id);
                }));
            }
            start.countDown();
            for (Future<EnrollmentResult> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        }

        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(5, snap.enrolledCount(), "capacity respected");
        assertEquals(learners - 5, snap.waitlistedCount(), "everyone else queued");
        Set<String> union = new HashSet<>(snap.enrolledLearners());
        union.addAll(snap.waitlistedLearners());
        assertEquals(learners, union.size(), "no duplicate IDs across membership");
        for (String id : snap.enrolledLearners()) {
            assertTrue(!snap.waitlistedLearners().contains(id), "no dual membership: " + id);
        }
    }

    private static void concurrentDuplicateRequests() throws Exception {
        InMemoryPrerequisiteRegistry registry = registry("L1");
        EnrollmentService service = service(registry, 5);

        CountDownLatch start = new CountDownLatch(1);
        List<EnrollmentOutcome> outcomes = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<EnrollmentOutcome>> futures = new ArrayList<>(30);
            for (int i = 0; i < 30; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return service.enroll("L1").outcome();
                }));
            }
            start.countDown();
            for (Future<EnrollmentOutcome> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }
        }

        long enrolled = outcomes.stream().filter(o -> o == EnrollmentOutcome.ENROLLED).count();
        long duplicates = outcomes.stream().filter(o -> o == EnrollmentOutcome.ALREADY_ENROLLED).count();
        assertEquals(1L, enrolled, "exactly one registration");
        assertEquals(29L, duplicates, "all others rejected as duplicates");
        assertEquals(List.of("L1"), service.snapshot().enrolledLearners(), "single membership");
    }

    private static void idsTrimmedAndCaseSensitive() {
        InMemoryPrerequisiteRegistry registry = registry("L1");
        registry.recordCompletion("l1", "ALG101");
        EnrollmentService service = service(registry, 2);

        assertEquals(EnrollmentOutcome.ENROLLED, service.enroll(" L1 ").outcome(), "id trimmed");
        assertEquals(List.of("L1"), service.snapshot().enrolledLearners(), "stored trimmed");
        assertEquals(EnrollmentOutcome.ALREADY_ENROLLED, service.enroll("L1").outcome(),
                "trimmed and untrimmed are the same learner");
        assertEquals(EnrollmentOutcome.ENROLLED, service.enroll("l1").outcome(),
                "case-sensitive: l1 != L1");
        assertEquals(List.of("L1", "l1"), service.snapshot().enrolledLearners(),
                "distinct learners after case difference");
        assertEquals(EnrollmentOutcome.DROPPED, service.drop("L1 ").outcome(), "drop trims too");
        assertEquals(List.of("l1"), service.snapshot().enrolledLearners(),
                "only l1 remains enrolled");
    }

    private static void multiSeatPromotionChain() {
        InMemoryPrerequisiteRegistry registry = registry("L1", "L2", "L3", "L4", "L5", "L6");
        EnrollmentService service = service(registry, 3);
        for (String id : List.of("L1", "L2", "L3")) {
            service.enroll(id);
        }
        for (String id : List.of("L4", "L5", "L6")) {
            service.enroll(id); // queue: L4, L5, L6
        }

        assertEquals("L4", service.drop("L1").promotedLearnerId(), "first drop, first queued");
        assertEquals("L5", service.drop("L2").promotedLearnerId(), "second drop, second queued");
        assertEquals("L6", service.drop("L3").promotedLearnerId(), "third drop, third queued");

        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(List.of("L4", "L5", "L6"), snap.enrolledLearners(),
                "all three promotions in FIFO order");
        assertTrue(snap.waitlistedLearners().isEmpty(), "queue drained");
        assertEquals(0, snap.availableSeats(), "capacity still respected");
    }

    private static void midQueueCancellation() {
        InMemoryPrerequisiteRegistry registry = registry("L1", "L2", "L3", "L4");
        EnrollmentService service = service(registry, 1);
        service.enroll("L1"); // only seat
        for (String id : List.of("L2", "L3", "L4")) {
            service.enroll(id); // queue: L2, L3, L4
        }

        assertEquals(EnrollmentOutcome.WAITLIST_CANCELLED, service.drop("L3").outcome(),
                "cancel the middle entry");
        assertEquals(List.of("L2", "L4"), service.snapshot().waitlistedLearners(),
                "remaining entries keep relative order");

        assertEquals("L2", service.drop("L1").promotedLearnerId(), "head still promoted first");
        assertEquals(List.of("L4"), service.snapshot().waitlistedLearners(),
                "L4 untouched behind the cancelled entry");
    }

    private static void cliDemoSmoke() {
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        java.io.PrintStream original = System.out;
        try (java.io.PrintStream replacement =
                     new java.io.PrintStream(buffer, true, java.nio.charset.StandardCharsets.UTF_8)) {
            System.setOut(replacement);
            RegistrationCli.main(new String[] {"demo"});
        } finally {
            System.setOut(original);
        }
        String out = buffer.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(out.contains("WAITLISTED"), "demo shows waitlist path");
        assertTrue(out.contains("DROPPED_AND_PROMOTED(CARA)"), "demo shows promotion");
        assertTrue(out.contains("WAITLIST_CANCELLED"), "demo shows cancellation");
        assertTrue(out.contains("final state"), "demo runs to completion");
        // Scenario-specific checks (Activity 12): exact strings, not bare words.
        assertTrue(out.contains("enroll DAN   -> ALREADY_WAITLISTED"),
                "demo shows duplicate waitlist request");
        assertTrue(out.contains("waitlistedLearners=[DAN, FRANK]"),
                "demo shows mid-queue cancellation preserving order");
        assertTrue(out.contains("DROPPED_AND_PROMOTED(FRANK)"),
                "demo shows ineligible head skipped and next eligible promoted");
        assertTrue(out.contains("drop CARA    -> DROPPED"), "demo shows a drop with no promotion");
        assertTrue(out.contains("availableSeats -> 1"), "demo shows the vacant seat");
        assertTrue(out.contains("enroll \"   \" -> INVALID_REQUEST"),
                "demo shows blank learner ID rejection");
        assertTrue(out.contains("enroll CARA  -> ENROLLED"),
                "demo shows re-enrolment after a successful drop");
        assertTrue(out.contains("enroll \"  CARA  \" -> ALREADY_ENROLLED"),
                "demo shows whitespace-normalized duplicate ID");
        assertTrue(out.contains("enroll ASHA  -> WAITLISTED   (re-enrolment while full"),
                "demo shows re-enrolment queueing when the offering is full");
        assertTrue(out.contains("registry     -> ASHA's ALG101 completion revoked while queued"),
                "demo shows a second eligibility lapse while queued");
        assertTrue(out.contains("drop FRANK   -> DROPPED   (ineligible head removed, nobody eligible)"),
                "demo shows vacancy when no queued learner is eligible");
        assertTrue(out.contains("final state  -> EnrollmentSnapshot[offeringId=CS101-2026, "
                        + "capacity=2, enrolledLearners=[CARA], waitlistedLearners=[]]"),
                "demo ends with capacity deliberately unused");
    }

    private static void vacantSeatWhenNoneEligible() {
        InMemoryPrerequisiteRegistry registry = registry("L1", "L2");
        EnrollmentService service = service(registry, 1);
        service.enroll("L1"); // only seat
        service.enroll("L2"); // queue: L2
        registry.removeCompletion("L2", "ALG101"); // no eligible candidate remains

        EnrollmentResult result = service.drop("L1");
        assertEquals(EnrollmentOutcome.DROPPED, result.outcome(), "nobody eligible to promote");
        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(0, snap.enrolledCount(), "no enrollee");
        assertTrue(snap.waitlistedLearners().isEmpty(), "ineligible head removed");
        assertEquals(1, snap.availableSeats(), "seat stays vacant until an eligible request");
    }

    private static void registryFailureDuringPromotion() {
        InMemoryPrerequisiteRegistry delegate = registry("L1", "L2", "L3", "L4");
        FlakyRegistry flaky = new FlakyRegistry(delegate);
        EnrollmentService service =
                new EnrollmentService(new CourseOffering("CS101", 2, PREREQ), flaky);
        service.enroll("L1");
        service.enroll("L2");
        service.enroll("L3"); // queue: L3

        flaky.fail = true;
        boolean threw = false;
        try {
            service.drop("L1");
        } catch (IllegalStateException expected) {
            threw = true;
        }
        assertTrue(threw, "lookup failure propagates to the caller");

        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(List.of("L2"), snap.enrolledLearners(), "drop remains applied");
        assertEquals(List.of("L3"), snap.waitlistedLearners(), "candidate stays at head");
        assertEquals(1, snap.availableSeats(), "seat stays open after the failure");

        flaky.fail = false; // recovery: a later request must self-heal the queue
        assertEquals(EnrollmentOutcome.WAITLISTED, service.enroll("L4").outcome(),
                "open seat goes to the queue head, not the newcomer");
        assertEquals(List.of("L2", "L3"), service.snapshot().enrolledLearners(),
                "queue head promoted on self-heal");
        assertEquals(List.of("L4"), service.snapshot().waitlistedLearners(),
                "newcomer appended behind the remainder");
    }

    private static void concurrentDropsPromoteExactlyOnce() throws Exception {
        InMemoryPrerequisiteRegistry registry = registry("L1", "L2", "L3", "L4", "L5", "L6");
        EnrollmentService service = service(registry, 3);
        for (String id : List.of("L1", "L2", "L3")) {
            service.enroll(id);
        }
        for (String id : List.of("L4", "L5", "L6")) {
            service.enroll(id); // queue: L4, L5, L6
        }

        CountDownLatch start = new CountDownLatch(1);
        List<EnrollmentResult> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<EnrollmentResult>> futures = new ArrayList<>(3);
            for (String id : List.of("L1", "L2", "L3")) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return service.drop(id);
                }));
            }
            start.countDown();
            for (Future<EnrollmentResult> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
        }

        for (EnrollmentResult result : results) {
            assertEquals(EnrollmentOutcome.DROPPED_AND_PROMOTED, result.outcome(),
                    "every drop promotes while candidates remain queued");
        }
        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(3, snap.enrolledCount(), "capacity respected");
        assertTrue(snap.waitlistedLearners().isEmpty(), "queue drained");
        Set<String> enrolled = new HashSet<>(snap.enrolledLearners());
        assertTrue(enrolled.containsAll(List.of("L4", "L5", "L6")),
                "exactly the queued learners were promoted, each exactly once");
    }

    private static void snapshotIsImmutable() {
        EnrollmentService service = service(2);
        service.enroll("L1");
        EnrollmentSnapshot snap = service.snapshot();

        boolean threw = false;
        try {
            snap.enrolledLearners().add("L9");
        } catch (UnsupportedOperationException expected) {
            threw = true;
        }
        assertTrue(threw, "snapshot lists are unmodifiable");
        assertEquals(List.of("L1"), service.snapshot().enrolledLearners(),
                "attempted mutation did not reach service state");
        assertEquals(List.of("L1"), snap.enrolledLearners(), "snapshot itself unchanged");
    }

    private static void offeringWithoutPrerequisites() {
        // Vacuous truth: an empty requirement set accepts any learner, even
        // one with no registry record at all.
        InMemoryPrerequisiteRegistry registry = new InMemoryPrerequisiteRegistry();
        EnrollmentService open =
                new EnrollmentService(new CourseOffering("OPEN", 2, Set.of()), registry);
        assertEquals(EnrollmentOutcome.ENROLLED, open.enroll("NEVER-RECORDED").outcome(),
                "no recorded history needed when nothing is required");
        assertEquals(EnrollmentOutcome.ENROLLED, open.enroll("ALSO-UNKNOWN").outcome(),
                "second unrecorded learner also eligible");
    }

    // --- helpers ------------------------------------------------------------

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

    private static void check(String name, ThrowingRunnable body) {
        try {
            body.run();
            passed++;
            System.out.println("PASS: " + name);
        } catch (Throwable t) {
            System.err.println("FAIL: " + name + " -- " + t);
            t.printStackTrace(System.err);
            System.exit(1);
        }
    }

    private static EnrollmentService service(int capacity) {
        return service(registry("L1", "L2", "L3", "L4", "L5"), capacity);
    }

    private static EnrollmentService service(InMemoryPrerequisiteRegistry registry, int capacity) {
        return new EnrollmentService(new CourseOffering("CS101", capacity, PREREQ), registry);
    }

    private static InMemoryPrerequisiteRegistry registry(String... learnerIds) {
        InMemoryPrerequisiteRegistry registry = new InMemoryPrerequisiteRegistry();
        for (String id : learnerIds) {
            registry.recordCompletion(id, "ALG101");
        }
        return registry;
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(message + ": expected <" + expected + "> but was <" + actual + ">");
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
