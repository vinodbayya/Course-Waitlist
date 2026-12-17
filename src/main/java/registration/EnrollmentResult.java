package registration;

/**
 * Result of an enrollment or drop request: the outcome plus, for
 * {@link EnrollmentOutcome#DROPPED_AND_PROMOTED}, the promoted learner's ID.
 *
 * @param outcome          the explicit outcome of the request
 * @param promotedLearnerId learner promoted by this drop, or {@code null} when
 *                          no promotion occurred
 */
public record EnrollmentResult(EnrollmentOutcome outcome, String promotedLearnerId) {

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
