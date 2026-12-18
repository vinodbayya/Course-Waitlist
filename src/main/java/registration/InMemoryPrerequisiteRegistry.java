package registration;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Minimal in-memory {@link PrerequisiteRegistry} used by the demo and tests.
 *
 * <p>Maps learner IDs to an <em>immutable snapshot</em> of their completed
 * prerequisite identifiers. Every write replaces a learner's entire set with a
 * new immutable copy inside {@link ConcurrentMap#compute}, and every
 * eligibility query performs a single {@code get()} and evaluates
 * {@code containsAll} against that one snapshot. A decision therefore observes
 * one consistent state of the learner's completions — never a torn view in
 * which prerequisite A is seen before its removal and prerequisite B after its
 * insertion. This is per-learner atomicity within one JVM; it is <b>not</b> a
 * distributed transaction across prerequisite sources (see design-spec §2).</p>
 *
 * <p>Learner IDs are stripped at every entry point with the same
 * {@code strip()} rule the service applies, so a completion recorded under a
 * padded ID is found under the canonical one.</p>
 */
public final class InMemoryPrerequisiteRegistry implements PrerequisiteRegistry {

    private final ConcurrentMap<String, Set<String>> completedByLearner = new ConcurrentHashMap<>();

    /** Records that {@code learnerId} has completed {@code prerequisiteId}. */
    public void recordCompletion(String learnerId, String prerequisiteId) {
        String learner = requireId(learnerId, "learnerId");
        String prerequisite = requireId(prerequisiteId, "prerequisiteId");
        completedByLearner.compute(learner, (key, current) -> {
            Set<String> updated = new HashSet<>(current == null ? Set.of() : current);
            updated.add(prerequisite);
            return Set.copyOf(updated);
        });
    }

    /** Records that {@code learnerId} has completed all of {@code prerequisiteIds}. */
    public void recordCompletions(String learnerId, Set<String> prerequisiteIds) {
        String learner = requireId(learnerId, "learnerId");
        if (prerequisiteIds == null) {
            throw new IllegalArgumentException("prerequisiteIds must not be null");
        }
        // Validate every element before mutating anything: a bad element must
        // not leave earlier completions half-applied behind a thrown exception.
        Set<String> validated = new HashSet<>(prerequisiteIds.size());
        for (String id : prerequisiteIds) {
            validated.add(requireId(id, "prerequisiteId"));
        }
        if (validated.isEmpty()) {
            return; // nothing to add; no map entry is created (set semantics)
        }
        // One compute for the whole bulk add: the new snapshot lands atomically.
        completedByLearner.compute(learner, (key, current) -> {
            Set<String> updated = new HashSet<>(current == null ? Set.of() : current);
            updated.addAll(validated);
            return Set.copyOf(updated);
        });
    }

    /**
     * Removes a previously recorded completion. Exists so tests can model a
     * learner whose eligibility regresses while they are waitlisted.
     */
    public void removeCompletion(String learnerId, String prerequisiteId) {
        String learner = requireId(learnerId, "learnerId");
        String prerequisite = requireId(prerequisiteId, "prerequisiteId");
        completedByLearner.computeIfPresent(learner, (key, current) -> {
            if (!current.contains(prerequisite)) {
                return current; // absent: no change, keep the snapshot as-is
            }
            Set<String> updated = new HashSet<>(current);
            updated.remove(prerequisite);
            return Set.copyOf(updated);
        });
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
        // Exactly one get(): the whole decision runs against a single
        // immutable snapshot, so concurrent updates cannot produce a torn view
        // across multiple prerequisite IDs.
        Set<String> completed = completedByLearner.get(learnerId.strip());
        return completed != null && completed.containsAll(requiredPrerequisites);
    }

    /**
     * @return the stripped ID, rejected when null or blank — the same
     *         normalization rule the service applies, so both boundaries agree
     *         on learner identity
     */
    private static String requireId(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be null or blank");
        }
        return value.strip();
    }
}
