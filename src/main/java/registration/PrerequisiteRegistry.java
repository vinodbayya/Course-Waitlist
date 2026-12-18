package registration;

import java.util.Set;

/**
 * Boundary to the source of truth for learner prerequisite status.
 *
 * <p>The service calls {@link #meetsPrerequisites(String, Set)} twice for every
 * waitlist promotion candidate: once when the request is accepted and again
 * immediately before promotion, because prerequisite state can change while a
 * learner waits. Implementations must return the current status at the time
 * they are called.</p>
 *
 * <p>The lookup is invoked while the service holds its state lock, so
 * implementations should be fast local/transactional reads. If a lookup throws,
 * the exception propagates to the caller; the service never treats a lookup
 * failure as an eligibility failure.</p>
 *
 * <p><b>Empty requirement contract:</b> an empty {@code requiredPrerequisites}
 * set means every requirement is vacuously met, so implementations must return
 * {@code true} for any non-null learner ID — including a learner with no
 * recorded history. A {@code null} learner ID or {@code null} set returns
 * {@code false}. {@link InMemoryPrerequisiteRegistry} implements exactly this
 * contract; other implementations must not drift from it, because the service's
 * behavior for prerequisite-free offerings depends on it.</p>
 *
 * <p><b>Canonical IDs:</b> the service strips Unicode whitespace from learner
 * IDs before every call, so implementations receive canonical IDs from the
 * service. The registry is also a public input boundary in this slice:
 * {@link InMemoryPrerequisiteRegistry} applies the same {@code strip()}
 * normalization at its own entry points, so a completion recorded under a
 * padded ID is found under the canonical one. Other implementations must
 * either normalize the same way or document that they require canonical
 * IDs.</p>
 *
 * <p><b>No reentrancy:</b> implementations must not call back into the
 * {@code EnrollmentService} from within a lookup. The service guards against
 * it (queue-head re-validation and a capacity re-check after every lookup),
 * but reentrant callbacks are outside this contract.</p>
 */
public interface PrerequisiteRegistry {

    /**
     * @return {@code true} if the learner has completed every identifier in
     *         {@code requiredPrerequisites} according to the current records
     */
    boolean meetsPrerequisites(String learnerId, Set<String> requiredPrerequisites);
}
