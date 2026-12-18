package registration;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Immutable defensive view of the service state.
 *
 * <p>The lists are copies taken under the service lock; mutating them is
 * impossible and mutating them would not affect service state in any case.
 * The canonical constructor enforces the cross-field invariants of a valid
 * state: positive capacity (matching {@link CourseOffering}), non-blank
 * learner IDs, enrolled never exceeding capacity, no duplicate IDs within
 * either list, and no learner in both lists at once.</p>
 *
 * @param offeringId        offering identifier
 * @param capacity          maximum enrolled learners
 * @param enrolledLearners  enrolled learner IDs in enrollment order
 * @param waitlistedLearners waitlisted learner IDs in FIFO order
 */
public record EnrollmentSnapshot(
        String offeringId,
        int capacity,
        List<String> enrolledLearners,
        List<String> waitlistedLearners) {

    public EnrollmentSnapshot {
        if (offeringId == null || offeringId.isBlank()) {
            throw new IllegalArgumentException("offeringId must not be null or blank");
        }
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive, got " + capacity);
        }
        enrolledLearners = List.copyOf(enrolledLearners);
        waitlistedLearners = List.copyOf(waitlistedLearners);
        // Cross-field invariants: reject states a valid offering/service
        // configuration can never produce, so a snapshot is always a valid
        // description of a state.
        if (enrolledLearners.size() > capacity) {
            throw new IllegalArgumentException("enrolled learners (" + enrolledLearners.size()
                    + ") exceed capacity (" + capacity + ")");
        }
        Set<String> enrolledSet = new HashSet<>(enrolledLearners.size());
        for (String id : enrolledLearners) {
            // List.copyOf above already rejects null elements with an NPE.
            if (id.isBlank()) {
                throw new IllegalArgumentException("enrolled learner IDs must not be blank");
            }
            enrolledSet.add(id);
        }
        if (enrolledSet.size() != enrolledLearners.size()) {
            throw new IllegalArgumentException("duplicate enrolled learner IDs");
        }
        Set<String> waitlistedSet = new HashSet<>(waitlistedLearners.size());
        for (String id : waitlistedLearners) {
            if (id.isBlank()) {
                throw new IllegalArgumentException("waitlisted learner IDs must not be blank");
            }
            waitlistedSet.add(id);
        }
        if (waitlistedSet.size() != waitlistedLearners.size()) {
            throw new IllegalArgumentException("duplicate waitlisted learner IDs");
        }
        for (String id : waitlistedSet) {
            if (enrolledSet.contains(id)) {
                throw new IllegalArgumentException(
                        "learner must not be enrolled and waitlisted at once: " + id);
            }
        }
    }

    public int enrolledCount() {
        return enrolledLearners.size();
    }

    public int waitlistedCount() {
        return waitlistedLearners.size();
    }

    public int availableSeats() {
        return capacity - enrolledLearners.size();
    }

    @Override
    public String toString() {
        return "EnrollmentSnapshot[offeringId=" + offeringId
                + ", capacity=" + capacity
                + ", enrolledLearners=" + enrolledLearners
                + ", waitlistedLearners=" + waitlistedLearners + "]";
    }
}
