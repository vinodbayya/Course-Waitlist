package registration;

/**
 * Result of an enrollment or drop request: the outcome plus, for
 * {@link EnrollmentOutcome#DROPPED_AND_PROMOTED}, the promoted learner's ID.
 *
 * <p>A drop normally frees exactly one seat and promotes exactly one learner,
 * so the ID identifies <em>the</em> promotion. When a failure-recovery state
 * has accumulated several open seats, one operation can promote multiple
 * learners in FIFO order; the result then carries the <b>first</b> promoted
 * ID, and {@code snapshot()} shows the full effect. Self-heal promotions
 * triggered inside {@code enroll} are likewise visible only in the snapshot,
 * because that result reports the caller's own outcome.</p>
 *
 * @param outcome          the explicit outcome of the request
 * @param promotedLearnerId first learner promoted by this operation, or
 *                          {@code null} when no promotion occurred
 */
public record EnrollmentResult(EnrollmentOutcome outcome, String promotedLearnerId) {

    public EnrollmentResult {
        if (outcome == null) {
            throw new IllegalArgumentException("outcome must not be null");
        }
        boolean promotion = outcome == EnrollmentOutcome.DROPPED_AND_PROMOTED;
        if (promotion) {
            if (promotedLearnerId == null || promotedLearnerId.isBlank()) {
                throw new IllegalArgumentException(
                        "promotedLearnerId must not be null or blank for DROPPED_AND_PROMOTED");
            }
        } else if (promotedLearnerId != null) {
            throw new IllegalArgumentException(
                    "promotedLearnerId must be null unless outcome is DROPPED_AND_PROMOTED");
        }
    }

    /** Result with no promotion (promoted learner is {@code null}). */
    public static EnrollmentResult of(EnrollmentOutcome outcome) {
        return new EnrollmentResult(outcome, null);
    }

    /** Result for a drop that promoted {@code promotedLearnerId}. */
    public static EnrollmentResult promoted(String promotedLearnerId) {
        if (promotedLearnerId == null || promotedLearnerId.isBlank()) {
            throw new IllegalArgumentException("promotedLearnerId must not be null or blank");
        }
        return new EnrollmentResult(EnrollmentOutcome.DROPPED_AND_PROMOTED, promotedLearnerId);
    }

    public boolean isPromotion() {
        return outcome == EnrollmentOutcome.DROPPED_AND_PROMOTED;
    }

    @Override
    public String toString() {
        return promotedLearnerId == null
                ? outcome.name()
                : outcome.name() + "(" + promotedLearnerId + ")";
    }
}
