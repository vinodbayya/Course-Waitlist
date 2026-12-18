package registration;

import java.util.HashSet;
import java.util.Set;

/**
 * Immutable description of the single course offering this slice manages.
 *
 * <p>Capacity and required prerequisites are fixed at construction; the service
 * does not support changing them after the offering is created. Required
 * prerequisite identifiers are normalized with {@code strip()} at construction,
 * matching the registry's storage rule, so padded configuration and canonical
 * completions refer to the same requirement.</p>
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
        offeringId = offeringId.strip();
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive, got " + capacity);
        }
        if (requiredPrerequisites == null) {
            requiredPrerequisites = Set.of();
        } else {
            // Validate before copy: Set.copyOf rejects nulls with a raw NPE,
            // and a blank entry would make the offering eligible-to-nobody
            // (recordCompletion rejects blank prerequisite IDs).
            //
            // Normalize with strip() — the same rule InMemoryPrerequisiteRegistry
            // applies when storing completions — so a requirement configured as
            // " ALG101 " matches a completion recorded as "ALG101". Stripping
            // into a set also collapses whitespace variants of one identifier
            // into a single requirement.
            Set<String> normalized = new HashSet<>(requiredPrerequisites.size());
            for (String prerequisite : requiredPrerequisites) {
                if (prerequisite == null || prerequisite.isBlank()) {
                    throw new IllegalArgumentException(
                            "requiredPrerequisites must not contain null or blank entries");
                }
                normalized.add(prerequisite.strip());
            }
            requiredPrerequisites = Set.copyOf(normalized);
        }
    }
}
