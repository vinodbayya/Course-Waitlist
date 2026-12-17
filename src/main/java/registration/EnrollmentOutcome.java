package registration;

/**
 * Explicit outcomes for enrollment and drop requests.
 *
 * <p>Expected failures are expressed as values rather than exceptions so
 * callers (and tests) can assert on the exact reason without inspecting
 * messages.</p>
 */
public enum EnrollmentOutcome {

    /** Learner took an available seat. */
    ENROLLED,

    /** Offering was full; learner was appended to the waitlist. */
    WAITLISTED,

    /** Duplicate request for an active enrollment. */
    ALREADY_ENROLLED,

    /** Duplicate request for an active waitlist entry. */
    ALREADY_WAITLISTED,

    /** Learner did not meet prerequisites at request time; no state changed. */
    PREREQUISITE_NOT_MET,

    /** Enrolled learner removed; no promotion occurred (no eligible candidate). */
    DROPPED,

    /** Enrolled learner removed and the next eligible waitlisted learner promoted. */
    DROPPED_AND_PROMOTED,

    /** Learner's waitlist entry was removed; capacity unaffected. */
    WAITLIST_CANCELLED,

    /** Learner was neither enrolled nor waitlisted; no state changed. */
    NOT_ENROLLED,

    /** Learner ID was null or blank; no state changed. */
    INVALID_REQUEST
}
