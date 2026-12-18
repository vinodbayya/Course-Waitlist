package registration;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Concurrency coverage, deliberately split from the sequential FIFO test:
 * concurrent requests do not execute in submission order (lock acquisition
 * order decides), so these tests assert <em>safety</em> invariants only —
 * capacity, uniqueness, membership exclusivity, and full accounting — never
 * queue order. Exact FIFO ordering is verified sequentially in
 * {@link EnrollmentServiceTest}.
 *
 * <p><b>Scope note:</b> the racing-eligibility tests here prove that flipping
 * prerequisite state during a promotion walk cannot corrupt <em>membership</em>
 * (capacity, exclusivity, accounting). They do <b>not</b> prove that an
 * eligibility <em>decision</em> observed one consistent prerequisite set —
 * that different property is pinned by
 * {@link #eligibilityDecisionNeverObservesATornMultiPrerequisiteSnapshot()}.</p>
 */
class ConcurrencyTest {

    private static final Set<String> PREREQ = Set.of("ALG101");
    private static final int CAPACITY = 5;
    private static final int LEARNERS = 50;
    private static final int TIMEOUT_SECONDS = 30;

    private static InMemoryPrerequisiteRegistry eligibleRegistry(Iterable<String> learnerIds) {
        InMemoryPrerequisiteRegistry registry = new InMemoryPrerequisiteRegistry();
        for (String id : learnerIds) {
            registry.recordCompletion(id, "ALG101");
        }
        return registry;
    }

    /**
     * Runs all tasks concurrently on virtual threads, released together by a
     * start latch. {@code Future.get} provides completion and exception
     * propagation for every task.
     *
     * <p><b>Bounded by one shared deadline:</b> each future receives only the
     * time remaining until a single deadline for the whole run, so tasks cannot
     * each consume a fresh timeout. On any failure or timeout the pool is
     * {@code shutdownNow()}'d (interrupting outstanding tasks) and awaited only
     * for a bounded grace period before the <em>original</em> exception is
     * rethrown — a hung task can never block the test indefinitely the way an
     * {@code ExecutorService.close()} inside try-with-resources would, and a
     * timeout names the task index that missed the deadline.</p>
     */
    private static <T> List<T> runConcurrently(List<java.util.concurrent.Callable<T>> tasks)
            throws Exception {
        ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>(tasks.size());
            for (java.util.concurrent.Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
            List<T> results = new ArrayList<>(futures.size());
            for (int i = 0; i < futures.size(); i++) {
                long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0) {
                    throw new TimeoutException("shared " + TIMEOUT_SECONDS
                            + "s deadline exhausted before task #" + i + " completed");
                }
                try {
                    results.add(futures.get(i).get(remainingNanos, TimeUnit.NANOSECONDS));
                } catch (TimeoutException missed) {
                    TimeoutException enriched = new TimeoutException("task #" + i
                            + " did not finish within the shared " + TIMEOUT_SECONDS + "s deadline");
                    enriched.initCause(missed);
                    throw enriched;
                }
            }
            return results;
        } catch (Exception failure) {
            // Never block on a potentially stuck pool: interrupt whatever is
            // still running, wait at most a bounded grace period, then report
            // the original failure (its stack trace is preserved).
            pool.shutdownNow();
            if (!pool.awaitTermination(10, TimeUnit.SECONDS)) {
                failure.addSuppressed(new IllegalStateException(
                        "tasks still running after shutdownNow and a 10s grace period"));
            }
            throw failure;
        } finally {
            // Orderly shutdown; instant when every task already completed.
            pool.shutdown();
        }
    }

    @Test
    void concurrentDistinctEnrollmentsRespectCapacityAndUniqueness() throws Exception {
        List<String> learnerIds = new ArrayList<>(LEARNERS);
        for (int i = 1; i <= LEARNERS; i++) {
            learnerIds.add("L" + i);
        }
        InMemoryPrerequisiteRegistry registry = eligibleRegistry(learnerIds);
        EnrollmentService service = new EnrollmentService(
                new CourseOffering("CS101", CAPACITY, PREREQ), registry);

        List<java.util.concurrent.Callable<EnrollmentResult>> tasks = learnerIds.stream()
                .map(id -> (java.util.concurrent.Callable<EnrollmentResult>) () -> service.enroll(id))
                .toList();
        List<EnrollmentResult> results = runConcurrently(tasks);

        // Every learner got exactly one decisive outcome.
        assertEquals(LEARNERS, results.size());
        long enrolledOutcomes = results.stream()
                .filter(r -> r.outcome() == EnrollmentOutcome.ENROLLED).count();
        long waitlistedOutcomes = results.stream()
                .filter(r -> r.outcome() == EnrollmentOutcome.WAITLISTED).count();
        assertEquals(CAPACITY, enrolledOutcomes, "exactly capacity learners enrolled");
        assertEquals(LEARNERS - CAPACITY, waitlistedOutcomes, "everyone else waitlisted");

        EnrollmentSnapshot snap = service.snapshot();
        // Invariants: capacity, uniqueness, exclusivity, full accounting.
        assertEquals(CAPACITY, snap.enrolledCount(), "no over-enrollment");
        assertEquals(LEARNERS - CAPACITY, snap.waitlistedCount());
        Set<String> union = new HashSet<>(snap.enrolledLearners());
        union.addAll(snap.waitlistedLearners());
        assertEquals(LEARNERS, union.size(), "no duplicate learner IDs");
        for (String id : snap.enrolledLearners()) {
            assertTrue(!snap.waitlistedLearners().contains(id),
                    id + " must not be enrolled and waitlisted simultaneously");
        }
        assertTrue(union.containsAll(learnerIds), "all 50 learners accounted for");
    }

    @Test
    void concurrentDuplicateEnrollmentOfSameLearnerRegistersOnce() throws Exception {
        InMemoryPrerequisiteRegistry registry = eligibleRegistry(List.of("L1"));
        EnrollmentService service = new EnrollmentService(
                new CourseOffering("CS101", CAPACITY, PREREQ), registry);

        List<java.util.concurrent.Callable<EnrollmentResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            tasks.add(() -> service.enroll("L1"));
        }
        List<EnrollmentResult> results = runConcurrently(tasks);

        long enrolled = results.stream()
                .filter(r -> r.outcome() == EnrollmentOutcome.ENROLLED).count();
        long duplicates = results.stream()
                .filter(r -> r.outcome() == EnrollmentOutcome.ALREADY_ENROLLED).count();
        assertEquals(1, enrolled, "exactly one registration");
        assertEquals(29, duplicates, "all other requests rejected as duplicates");

        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(1, snap.enrolledCount());
        assertEquals(List.of("L1"), snap.enrolledLearners());
        assertTrue(snap.waitlistedLearners().isEmpty());
    }

    @Test
    void concurrentDuplicateWaitlistJoinsCreateSingleQueueEntry() throws Exception {
        InMemoryPrerequisiteRegistry registry = eligibleRegistry(List.of("L1", "L2", "L3", "L9"));
        EnrollmentService service = new EnrollmentService(
                new CourseOffering("CS101", 2, PREREQ), registry);
        service.enroll("L1");
        service.enroll("L2"); // full

        List<java.util.concurrent.Callable<EnrollmentResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            tasks.add(() -> service.enroll("L9"));
        }
        List<EnrollmentResult> results = runConcurrently(tasks);

        long waitlisted = results.stream()
                .filter(r -> r.outcome() == EnrollmentOutcome.WAITLISTED).count();
        long duplicates = results.stream()
                .filter(r -> r.outcome() == EnrollmentOutcome.ALREADY_WAITLISTED).count();
        assertEquals(1, waitlisted, "exactly one queue entry created");
        assertEquals(29, duplicates);

        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(2, snap.enrolledCount());
        assertEquals(List.of("L9"), snap.waitlistedLearners(), "no duplicate queue entries");
    }

    @Test
    void concurrentDropsPromoteEveryQueuedLearnerExactlyOnce() throws Exception {
        List<String> enrolledIds = List.of("L1", "L2", "L3", "L4", "L5");
        List<String> queuedIds = List.of("L6", "L7", "L8", "L9", "L10");
        List<String> all = new ArrayList<>(enrolledIds);
        all.addAll(queuedIds);

        InMemoryPrerequisiteRegistry registry = eligibleRegistry(all);
        EnrollmentService service = new EnrollmentService(
                new CourseOffering("CS101", CAPACITY, PREREQ), registry);
        for (String id : enrolledIds) {
            service.enroll(id);
        }
        for (String id : queuedIds) {
            service.enroll(id); // queue: L6..L10
        }

        // Every enrolled learner drops concurrently; each drop frees one seat
        // while at least one candidate remains queued, so every drop must
        // promote exactly one learner (order is not asserted here).
        List<java.util.concurrent.Callable<EnrollmentResult>> tasks = enrolledIds.stream()
                .map(id -> (java.util.concurrent.Callable<EnrollmentResult>) () -> service.drop(id))
                .toList();
        List<EnrollmentResult> results = runConcurrently(tasks);

        assertEquals(CAPACITY, results.size());
        for (EnrollmentResult result : results) {
            assertEquals(EnrollmentOutcome.DROPPED_AND_PROMOTED, result.outcome(),
                    "every drop must promote while candidates remain queued");
        }

        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(CAPACITY, snap.enrolledCount(), "capacity still respected");
        assertTrue(snap.waitlistedLearners().isEmpty(), "queue fully drained");
        assertEquals(queuedIds.stream().sorted().toList(),
                snap.enrolledLearners().stream().sorted().toList(),
                "exactly the previously waitlisted learners are enrolled");
    }

    @Test
    void concurrentSnapshotsNeverShowMoreThanCapacity() throws Exception {
        List<String> learnerIds = new ArrayList<>(40);
        for (int i = 1; i <= 40; i++) {
            learnerIds.add("S" + i);
        }
        InMemoryPrerequisiteRegistry registry = eligibleRegistry(learnerIds);
        EnrollmentService service = new EnrollmentService(
                new CourseOffering("CS101", CAPACITY, PREREQ), registry);

        List<Integer> observedCounts = new ArrayList<>();
        List<java.util.concurrent.Callable<Void>> tasks = new ArrayList<>();
        for (String id : learnerIds) {
            tasks.add(() -> {
                service.enroll(id);
                return null;
            });
        }
        for (int i = 0; i < 10; i++) {
            tasks.add(() -> {
                synchronized (observedCounts) {
                    observedCounts.add(service.snapshot().enrolledCount());
                }
                return null;
            });
        }

        runConcurrently(tasks);

        for (int count : observedCounts) {
            assertTrue(count <= CAPACITY,
                    "snapshot observed " + count + " enrolled, above capacity " + CAPACITY);
        }
        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(CAPACITY, snap.enrolledCount());
        assertEquals(40 - CAPACITY, snap.waitlistedCount());
    }

    // --- Mixed-operation interleavings (F5) ---------------------------------

    @Test
    void mixedConcurrentEnrollsAndDropsPreserveSafetyInvariants() throws Exception {
        List<String> enrolledIds = List.of("E1", "E2", "E3", "E4", "E5");
        List<String> queuedIds = List.of("Q1", "Q2", "Q3");
        List<String> newcomers = new ArrayList<>(20);
        for (int i = 1; i <= 20; i++) {
            newcomers.add("N" + i);
        }
        List<String> all = new ArrayList<>(enrolledIds);
        all.addAll(queuedIds);
        all.addAll(newcomers);

        InMemoryPrerequisiteRegistry registry = eligibleRegistry(all);
        EnrollmentService service = new EnrollmentService(
                new CourseOffering("CS101", CAPACITY, PREREQ), registry);
        for (String id : enrolledIds) {
            service.enroll(id);
        }
        for (String id : queuedIds) {
            service.enroll(id); // queue: Q1..Q3
        }

        // Enrollers race droppers: the exact workload where promotion could
        // race a new seat request. Assert safety invariants only.
        List<java.util.concurrent.Callable<EnrollmentOutcome>> tasks = new ArrayList<>();
        for (String id : enrolledIds) {
            tasks.add(() -> service.drop(id).outcome());
        }
        for (String id : newcomers) {
            tasks.add(() -> service.enroll(id).outcome());
        }
        List<EnrollmentOutcome> outcomes = runConcurrently(tasks);

        assertEquals(enrolledIds.size() + newcomers.size(), outcomes.size());
        for (EnrollmentOutcome outcome : outcomes) {
            assertTrue(outcome == EnrollmentOutcome.DROPPED
                            || outcome == EnrollmentOutcome.DROPPED_AND_PROMOTED
                            || outcome == EnrollmentOutcome.ENROLLED
                            || outcome == EnrollmentOutcome.WAITLISTED,
                    "unexpected outcome under race: " + outcome);
        }

        EnrollmentSnapshot snap = service.snapshot();
        assertTrue(snap.enrolledCount() <= CAPACITY, "capacity never exceeded");
        Set<String> union = new HashSet<>(snap.enrolledLearners());
        union.addAll(snap.waitlistedLearners());
        assertEquals(all.size() - enrolledIds.size(), union.size(),
                "every non-dropping learner accounted for exactly once");
        for (String id : snap.enrolledLearners()) {
            assertTrue(!snap.waitlistedLearners().contains(id),
                    id + " must not be enrolled and waitlisted simultaneously");
        }
        for (String id : enrolledIds) {
            assertTrue(!union.contains(id), id + " dropped out and must not reappear");
        }
        assertTrue(union.containsAll(newcomers), "no newcomer lost");
        assertTrue(union.containsAll(queuedIds), "no queued learner lost");
    }

    @Test
    void concurrentDuplicateDropsOfSameEnrolledLearnerChangeStateExactlyOnce() throws Exception {
        List<String> all = List.of("L1", "L2", "L3", "L4", "L5", "L6");
        InMemoryPrerequisiteRegistry registry = eligibleRegistry(all);
        EnrollmentService service = new EnrollmentService(
                new CourseOffering("CS101", CAPACITY, PREREQ), registry);
        for (String id : all) {
            service.enroll(id); // L6 queued behind L1..L5
        }

        List<java.util.concurrent.Callable<EnrollmentResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            tasks.add(() -> service.drop("L1"));
        }
        List<EnrollmentResult> results = runConcurrently(tasks);

        long promoted = results.stream()
                .filter(r -> r.outcome() == EnrollmentOutcome.DROPPED_AND_PROMOTED).count();
        long notEnrolled = results.stream()
                .filter(r -> r.outcome() == EnrollmentOutcome.NOT_ENROLLED).count();
        assertEquals(1, promoted, "exactly one drop wins and promotes");
        assertEquals(29, notEnrolled, "all other drops see no membership");

        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(List.of("L2", "L3", "L4", "L5", "L6"), snap.enrolledLearners(),
                "one seat freed, L6 promoted exactly once, no other change");
        assertTrue(snap.waitlistedLearners().isEmpty());
    }

    @Test
    void concurrentDuplicateCancelsOfSameQueuedLearnerRemoveExactlyOneEntry() throws Exception {
        InMemoryPrerequisiteRegistry registry = eligibleRegistry(List.of("L1", "L2", "L9"));
        EnrollmentService service = new EnrollmentService(
                new CourseOffering("CS101", 2, PREREQ), registry);
        service.enroll("L1");
        service.enroll("L2"); // full
        service.enroll("L9"); // queue: L9

        List<java.util.concurrent.Callable<EnrollmentResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            tasks.add(() -> service.drop("L9"));
        }
        List<EnrollmentResult> results = runConcurrently(tasks);

        long cancelled = results.stream()
                .filter(r -> r.outcome() == EnrollmentOutcome.WAITLIST_CANCELLED).count();
        long notEnrolled = results.stream()
                .filter(r -> r.outcome() == EnrollmentOutcome.NOT_ENROLLED).count();
        assertEquals(1, cancelled, "exactly one cancellation");
        assertEquals(29, notEnrolled);

        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(List.of("L1", "L2"), snap.enrolledLearners(), "capacity unaffected");
        assertTrue(snap.waitlistedLearners().isEmpty(), "entry removed exactly once");
    }

    @Test
    void eligibilityMutationRacingPromotionPreservesSafetyInvariants() throws Exception {
        List<String> enrolledIds = List.of("E1", "E2", "E3");
        List<String> queuedIds = List.of("Q1", "Q2", "Q3", "Q4", "Q5", "Q6");
        List<String> all = new ArrayList<>(enrolledIds);
        all.addAll(queuedIds);

        InMemoryPrerequisiteRegistry registry = eligibleRegistry(all);
        EnrollmentService service = new EnrollmentService(
                new CourseOffering("CS101", 3, PREREQ), registry);
        for (String id : enrolledIds) {
            service.enroll(id);
        }
        for (String id : queuedIds) {
            service.enroll(id);
        }

        List<java.util.concurrent.Callable<EnrollmentOutcome>> tasks = new ArrayList<>();
        for (String id : enrolledIds) {
            tasks.add(() -> service.drop(id).outcome());
        }
        // Flip eligibility of queued learners while the promotion walks them:
        // outcomes are racy by design; only safety invariants are asserted.
        // (Membership safety, NOT eligibility-decision consistency — see the
        // torn-snapshot test below for that property.)
        tasks.add(() -> {
            for (int i = 0; i < 200; i++) {
                for (String id : queuedIds) {
                    if ((i & 1) == 0) {
                        registry.removeCompletion(id, "ALG101");
                    } else {
                        registry.recordCompletion(id, "ALG101");
                    }
                }
            }
            return EnrollmentOutcome.INVALID_REQUEST; // sentinel, not a service outcome
        });
        runConcurrently(tasks);

        EnrollmentSnapshot snap = service.snapshot();
        assertTrue(snap.enrolledCount() <= 3, "capacity never exceeded during race");
        Set<String> union = new HashSet<>(snap.enrolledLearners());
        union.addAll(snap.waitlistedLearners());
        assertEquals(union.size(), snap.enrolledCount() + snap.waitlistedCount(),
                "no duplicate learner IDs");
        for (String id : snap.enrolledLearners()) {
            assertTrue(!snap.waitlistedLearners().contains(id),
                    id + " must not be enrolled and waitlisted simultaneously");
        }
        for (String id : enrolledIds) {
            assertTrue(!union.contains(id), id + " dropped out and must not reappear");
        }
        // Queued learners may legitimately vanish (removed as ineligible heads
        // mid-walk by policy) — only membership safety is asserted here.
    }

    @Test
    void eligibilityDecisionNeverObservesATornMultiPrerequisiteSnapshot() throws Exception {
        // F-02: a containsAll over a mutable shared set is a SEQUENCE of
        // single-key reads, so a reader could once observe prerequisite A
        // before its removal and prerequisite B after its insertion — a
        // "true" for a state that never existed. The registry now stores one
        // immutable snapshot per learner: a writer flips {ALG101} <-> {PHY101}
        // (remove-then-add, so the two are NEVER both stored), while readers
        // repeatedly evaluate the two-prerequisite requirement. The external
        // review reproduced the torn read against the pre-fix code; here the
        // observation must be impossible.
        InMemoryPrerequisiteRegistry registry = new InMemoryPrerequisiteRegistry();
        registry.recordCompletion("L1", "ALG101");
        Set<String> required = Set.of("ALG101", "PHY101");
        AtomicBoolean writing = new AtomicBoolean(true);
        AtomicLong tornObservations = new AtomicLong();

        List<java.util.concurrent.Callable<Void>> tasks = new ArrayList<>();
        tasks.add(() -> {
            for (int i = 0; i < 20_000; i++) {
                registry.removeCompletion("L1", "ALG101");  // {ALG101} -> {}
                registry.recordCompletion("L1", "PHY101");  // {} -> {PHY101}
                registry.removeCompletion("L1", "PHY101");  // {PHY101} -> {}
                registry.recordCompletion("L1", "ALG101");  // {} -> {ALG101}
            }
            writing.set(false);
            return null;
        });
        for (int reader = 0; reader < 4; reader++) {
            tasks.add(() -> {
                while (writing.get()) {
                    if (registry.meetsPrerequisites("L1", required)) {
                        tornObservations.incrementAndGet();
                    }
                }
                return null;
            });
        }
        runConcurrently(tasks);

        assertEquals(0, tornObservations.get(),
                "the writer never stores both prerequisites, so eligibility must never be true");
        // Final state is a valid single-side snapshot either way.
        assertTrue(registry.meetsPrerequisites("L1", Set.of("ALG101"))
                        || registry.meetsPrerequisites("L1", Set.of("PHY101")),
                "registry still holds exactly one side after the race");
    }

    @Test
    void concurrentMixedWhitespaceFormsOfSameLearnerRegisterExactlyOnce() throws Exception {
        InMemoryPrerequisiteRegistry registry = eligibleRegistry(List.of("L1"));
        EnrollmentService service = new EnrollmentService(
                new CourseOffering("CS101", 2, PREREQ), registry);

        String[] forms = {"L1", " L1", "L1 ", "  L1  "};
        List<java.util.concurrent.Callable<EnrollmentResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 32; i++) {
            String form = forms[i % forms.length];
            tasks.add(() -> service.enroll(form));
        }
        List<EnrollmentResult> results = runConcurrently(tasks);

        long enrolled = results.stream()
                .filter(r -> r.outcome() == EnrollmentOutcome.ENROLLED).count();
        long duplicates = results.stream()
                .filter(r -> r.outcome() == EnrollmentOutcome.ALREADY_ENROLLED).count();
        assertEquals(1, enrolled, "normalization under the monitor: exactly one registration");
        assertEquals(31, duplicates, "all whitespace variants collapse to one learner");

        EnrollmentSnapshot snap = service.snapshot();
        assertEquals(List.of("L1"), snap.enrolledLearners(),
                "stored identity is the stripped form");
    }
}
