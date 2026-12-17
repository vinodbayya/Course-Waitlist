package registration;

import java.util.List;

/**
 * Immutable defensive view of the service state.
 *
 * <p>The lists are copies taken under the service lock; mutating them is
 * impossible and mutating them would not affect service state in any case.</p>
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
        if (capacity < 0) {
            throw new IllegalArgumentException("capacity must not be negative, got " + capacity);
        }
        enrolledLearners = List.copyOf(enrolledLearners);
        waitlistedLearners = List.copyOf(waitlistedLearners);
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
