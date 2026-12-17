package registration;

import java.util.Set;

/**
 * Immutable description of the single course offering this slice manages.
 *
 * <p>Capacity and required prerequisites are fixed at construction; the service
 * does not support changing them after the offering is created.</p>
 *
 * @param offeringId           non-blank offering identifier
 * @param capacity             positive maximum number of enrolled learners
 * @param requiredPrerequisites immutable set of prerequisite identifiers required for eligibility
 */
public record CourseOffering(String offeringId, int capacity, Set<String> requiredPrerequisites) {

    public CourseOffering {
        if (offeringId == null || offeringId.isBlank()) {
            throw new IllegalArgumentException("offeringId must not be null or blank");
        }
        offeringId = offeringId.trim();
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive, got " + capacity);
        }
        requiredPrerequisites = requiredPrerequisites == null ? Set.of() : Set.copyOf(requiredPrerequisites);
    }
}
