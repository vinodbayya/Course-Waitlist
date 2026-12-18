package registration;

import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.Objects;

/**
 * Application service owning enrollment and waitlist state for exactly one
 * {@link CourseOffering}.
 *
 * <h2>Scope</h2>
 * <p>Enrollment, drop, waitlist cancellation, FIFO promotion, and immutable
 * snapshots. No HTTP, persistence, or multi-offering support.</p>
 *
 * <h2>Membership rule</h2>
 * <p>A learner has at most one <em>active</em> membership: enrolled or
 * waitlisted, never both, never duplicated within either collection. After a
 * successful drop or cancellation the learner may submit a new request; this
 * interprets "enroll only once" as one active registration rather than a
 * permanent ban after a historical drop.</p>
 *
 * <h2>Eligibility</h2>
 * <p>Checked at request time and revalidated immediately before promotion
 * using the registry's <em>current</em> records. During promotion the queue is
 * walked from the head: an ineligible head is permanently removed and traversal
 * continues; eligible learners are promoted in FIFO order while seats remain
 * (a normal drop frees one seat and so promotes exactly one; only a
 * failure-recovery state that has accumulated several vacancies promotes
 * more); if no eligible learner remains the seat stays vacant. A lookup
 * failure propagates to the caller and never removes the candidate being
 * inspected.</p>
 *
 * <h2>Concurrency</h2>
 * <p>All reads and mutations of enrollment/waitlist state happen in
 * {@code synchronized} methods, i.e. under this instance's intrinsic monitor.
 * This yields serialized, linearizable state transitions within one instance
 * in one JVM; it does not coordinate multiple instances or JVMs. <b>The service
 * instance must be the sole owner of the offering's mutable state</b> — never
 * create multiple service instances that independently manage the same
 * offering. No mutable collection is ever exposed through an accessor;
 * snapshots return immutable copies. FIFO means the order requests are accepted
 * under this monitor, not client submission timestamps.</p>
 */
public final class EnrollmentService {

    private final CourseOffering offering;
    private final PrerequisiteRegistry prerequisiteRegistry;

    /** Insertion-ordered enrolled learner IDs (max = offering capacity). */
    private final LinkedHashSet<String> enrolled = new LinkedHashSet<>();

    /** Waitlisted learner IDs in accepted-request FIFO order. */
    private final ArrayDeque<String> waitlist = new ArrayDeque<>();

    public EnrollmentService(CourseOffering offering, PrerequisiteRegistry prerequisiteRegistry) {
        this.offering = Objects.requireNonNull(offering, "offering");
        this.prerequisiteRegistry = Objects.requireNonNull(prerequisiteRegistry, "prerequisiteRegistry");
    }

    /**
     * Enrolls the learner if a seat is available and prerequisites are met,
     * otherwise appends them to the waitlist when the offering is full.
     *
     * <p>Idempotent for active memberships: repeat requests return
     * {@link EnrollmentOutcome#ALREADY_ENROLLED} or
     * {@link EnrollmentOutcome#ALREADY_WAITLISTED} without mutating state.</p>
     *
     * <p>When a seat is open while the queue is non-empty (only reachable
     * after a failed promotion lookup), <em>all</em> eligible queue heads are
     * drained first — however many vacancies have accumulated — so a new
     * request never bypasses the queue. If that drain's eligibility lookup
     * throws, the exception propagates with the same partial-walk semantics
     * as {@link #drop(String)}. Promotions performed by this self-heal are
     * not reported in the result (the outcome is the caller's own); the
     * snapshot shows their effect.</p>
     */
    public synchronized EnrollmentResult enroll(String learnerId) {
        String id = normalize(learnerId);
        if (id == null) {
            return EnrollmentResult.of(EnrollmentOutcome.INVALID_REQUEST);
        }
        if (enrolled.contains(id)) {
            return EnrollmentResult.of(EnrollmentOutcome.ALREADY_ENROLLED);
        }
        if (waitlist.contains(id)) {
            return EnrollmentResult.of(EnrollmentOutcome.ALREADY_WAITLISTED);
        }
        if (!prerequisiteRegistry.meetsPrerequisites(id, offering.requiredPrerequisites())) {
            return EnrollmentResult.of(EnrollmentOutcome.PREREQUISITE_NOT_MET);
        }
        // Self-heal: an open seat alongside a non-empty queue can only exist
        // after a failed promotion lookup (see drop). Drain every eligible
        // head while seats remain so a new request can never jump the queue;
        // with an empty queue this is a no-op and behavior is unchanged.
        if (!waitlist.isEmpty() && enrolled.size() < offering.capacity()) {
            promoteFromWaitlist();
        }
        if (enrolled.size() < offering.capacity()) {
            enrolled.add(id);
            return EnrollmentResult.of(EnrollmentOutcome.ENROLLED);
        }
        waitlist.addLast(id);
        return EnrollmentResult.of(EnrollmentOutcome.WAITLISTED);
    }

    /**
     * Drops an enrolled learner (promoting eligible waitlisted learners into
     * every open seat, normally exactly one) or cancels an active waitlist
     * entry.
     *
     * <p>Unknown or repeated drops return {@link EnrollmentOutcome#NOT_ENROLLED}
     * without mutating state. If the eligibility lookup throws during
     * promotion, the drop remains applied, the inspected candidate stays at the
     * head of the queue, the seat stays open, and the exception propagates.
     * When several seats are open (only reachable after earlier failed
     * lookups), the drain promotes in FIFO order and the result carries the
     * <em>first</em> promoted ID; the snapshot shows the full effect.</p>
     */
    public synchronized EnrollmentResult drop(String learnerId) {
        String id = normalize(learnerId);
        if (id == null) {
            return EnrollmentResult.of(EnrollmentOutcome.INVALID_REQUEST);
        }
        if (waitlist.remove(id)) {
            return EnrollmentResult.of(EnrollmentOutcome.WAITLIST_CANCELLED);
        }
        if (!enrolled.remove(id)) {
            return EnrollmentResult.of(EnrollmentOutcome.NOT_ENROLLED);
        }
        String promoted = promoteFromWaitlist();
        return promoted != null
                ? EnrollmentResult.promoted(promoted)
                : EnrollmentResult.of(EnrollmentOutcome.DROPPED);
    }

    /**
     * Returns an immutable snapshot of the current state, taken under the
     * instance monitor.
     */
    public synchronized EnrollmentSnapshot snapshot() {
        return new EnrollmentSnapshot(
                offering.offeringId(),
                offering.capacity(),
                java.util.List.copyOf(enrolled),
                java.util.List.copyOf(waitlist));
    }

    public CourseOffering offering() {
        return offering;
    }

    /**
     * Walks the waitlist from the head while seats remain: permanently removes
     * ineligible heads and promotes eligible learners in FIFO order until the
     * offering is full or the queue is exhausted. Never removes the candidate
     * whose eligibility lookup fails — that exception propagates with the
     * candidate still queued.
     *
     * <p>Normally called once per freed seat, so exactly one learner is
     * promoted. A failure-recovery state can have accumulated several
     * vacancies, in which case this drain fills all of them from the queue
     * before any newcomer is admitted.</p>
     *
     * <p>Only called from {@link #drop(String)} and {@link #enroll(String)}
     * while holding this instance's monitor; not synchronized itself.</p>
     *
     * @return the first promoted learner ID (FIFO), or {@code null} when no
     *         promotion occurred (queue empty or no eligible candidate)
     */
    private String promoteFromWaitlist() {
        String firstPromoted = null;
        // Capacity term at the top is defense-in-depth: by invariant a seat is
        // always open when this is called (drop just freed one, enroll checked).
        while (enrolled.size() < offering.capacity() && !waitlist.isEmpty()) {
            String head = waitlist.peekFirst();
            // Evaluate before removing: a throwing lookup must leave the candidate queued.
            boolean eligible = prerequisiteRegistry.meetsPrerequisites(head, offering.requiredPrerequisites());
            // The lookup is an external call and the monitor is reentrant: a
            // registry that calls back into the service could have drained or
            // restructured the queue under us. Only touch the queue while our
            // candidate is still at its head — otherwise re-evaluate.
            if (!head.equals(waitlist.peekFirst())) {
                continue;
            }
            if (!eligible) {
                // Ineligible at promotion time: permanently removed from this queue.
                waitlist.removeFirst();
                continue;
            }
            waitlist.removeFirst();
            // Defense-in-depth: with the head guard above, reaching here with
            // a full seat would require the queue to be untouched while a
            // reentrant call filled the seat — keep the check so capacity can
            // never be exceeded even if that assumption ever breaks.
            if (enrolled.size() < offering.capacity()) {
                enrolled.add(head);
                if (firstPromoted == null) {
                    firstPromoted = head;
                }
                continue; // keep draining while seats remain
            }
            waitlist.addFirst(head);
            break;
        }
        return firstPromoted;
    }

    /** @return the stripped ID, or {@code null} when the input is null/blank */
    private static String normalize(String learnerId) {
        if (learnerId == null) {
            return null;
        }
        // strip() (Unicode whitespace) matches isBlank() used by the offering
        // and registry validators, so all boundaries agree on "blank".
        String stripped = learnerId.strip();
        return stripped.isEmpty() ? null : stripped;
    }
}
