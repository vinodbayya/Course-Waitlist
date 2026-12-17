package registration;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Minimal in-memory {@link PrerequisiteRegistry} used by the demo and tests.
 *
 * <p>Maps learner IDs to completed prerequisite identifiers. Backed by a
 * {@link ConcurrentHashMap} so its own data is safe for concurrent reads;
 * eligibility queries therefore reflect the latest recorded completions even
 * when the service revalidates a queue head mid-traversal.</p>
 */
public final class InMemoryPrerequisiteRegistry implements PrerequisiteRegistry {

    private final ConcurrentMap<String, Set<String>> completedByLearner = new ConcurrentHashMap<>();

    /** Records that {@code learnerId} has completed {@code prerequisiteId}. */
    public void recordCompletion(String learnerId, String prerequisiteId) {
        requireId(learnerId, "learnerId");
        requireId(prerequisiteId, "prerequisiteId");
        completedByLearner.computeIfAbsent(learnerId, k -> ConcurrentHashMap.newKeySet())
                .add(prerequisiteId);
    }

    /** Records that {@code learnerId} has completed all of {@code prerequisiteIds}. */
    public void recordCompletions(String learnerId, Set<String> prerequisiteIds) {
        requireId(learnerId, "learnerId");
        if (prerequisiteIds == null) {
            throw new IllegalArgumentException("prerequisiteIds must not be null");
        }
        // Validate every element before mutating anything: a bad element must
        // not leave earlier completions half-applied behind a thrown exception.
        for (String id : prerequisiteIds) {
            requireId(id, "prerequisiteId");
        }
        for (String id : prerequisiteIds) {
            completedByLearner.computeIfAbsent(learnerId, k -> ConcurrentHashMap.newKeySet())
                    .add(id);
        }
    }

    /**
     * Removes a previously recorded completion. Exists so tests can model a
     * learner whose eligibility regresses while they are waitlisted.
     */
    public void removeCompletion(String learnerId, String prerequisiteId) {
        requireId(learnerId, "learnerId");
        requireId(prerequisiteId, "prerequisiteId");
        Set<String> completed = completedByLearner.get(learnerId);
        if (completed != null) {
            completed.remove(prerequisiteId);
        }
    }

    @Override
    public boolean meetsPrerequisites(String learnerId, Set<String> requiredPrerequisites) {
        if (learnerId == null || requiredPrerequisites == null) {
            return false;
        }
        if (requiredPrerequisites.isEmpty()) {
            // Vacuous truth: an offering with no prerequisites accepts any
            // learner, even one with no registry record at all.
            return true;
        }
        Set<String> completed = completedByLearner.get(learnerId);
        return completed != null && completed.containsAll(requiredPrerequisites);
    }

    private static void requireId(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be null or blank");
        }
    }
}
