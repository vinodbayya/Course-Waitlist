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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Concurrency coverage, deliberately split from the sequential FIFO test:
 * concurrent requests do not execute in submission order (lock acquisition
 * order decides), so these tests assert <em>safety</em> invariants only —
 * capacity, uniqueness, membership exclusivity, and full accounting — never
 * queue order. Exact FIFO ordering is verified sequentially in
 * {@link EnrollmentServiceTest}.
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
     * start latch. {@code Future.get(timeout)} provides completion and
     * exception propagation for every task.
     */
    private static <T> List<T> runConcurrently(List<java.util.concurrent.Callable<T>> tasks)
            throws Exception {
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>(tasks.size());
            for (java.util.concurrent.Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>(futures.size());
            for (Future<T> future : futures) {
                results.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            return results;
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
}
