# Limitations and Follow-up Risks

1. **In-memory state is transient.** Process restart loses enrollment and
   waitlist state. Intentional for the permitted fallback (no starter project
   was supplied).
2. **Single-JVM coordination only.** One intrinsic monitor
   (`synchronized` methods) protects one `EnrollmentService` instance, which
   must be the sole owner of the offering's mutable state. Multiple instances
   or application nodes would need transactional persistence plus
   uniqueness/capacity enforcement in a shared store (row locks or a
   transactional boundary).
3. **Prerequisite source is illustrative.** `InMemoryPrerequisiteRegistry` is
   not connected to a student/course system. A production adapter must provide
   current, reliable eligibility and define how prerequisite changes are
   synchronized — including the case where the lookup is a remote call, which
   must not be made while holding the instance monitor in production.
   "Current" for this implementation means *the latest committed per-learner
   completion snapshot at the moment of the call*: writes replace a learner's
   whole set atomically and one eligibility decision reads exactly one
   snapshot, so a multi-prerequisite check can never see a torn view. That is
   per-learner atomicity within one JVM — **not** a distributed transaction
   spanning a real prerequisite source and the enrollment store; a production
   design must define the transactional boundary across both.
4. **Lookup failures during promotion surface to the caller.** The drop itself
   remains applied; the queue candidate remains at the head and the seat stays
   open. Progress made earlier in the same walk (promotions, ineligible-head
   removals) is **not** rolled back — the walk is not transactional (see
   design-spec §5). The next **valid, non-duplicate enrollment request that
   passes prerequisite validation** self-heals that state (eligible queue
   heads drain first, so the queue is never bypassed), but a production
   service may still need retry or operational handling around the failure
   itself.
5. **Linear data structures.** `LinkedHashSet`/`ArrayDeque` give `O(W)`
   membership checks and `O(W)` cancellation of an arbitrary waitlisted
   learner. Fine for a bounded slice, not for a large registration workload.
6. **One offering, one active request.** No support for multiple offerings,
   terms, sections, cross-course constraints, registration windows, time
   conflicts, or waitlist priority classes. "Enroll only once" is interpreted
   as one *active* membership; re-enrollment after a drop is allowed.
7. **Skip-and-remove policy is a choice, not a universal answer.** An
   ineligible learner at the head is permanently removed and must re-request;
   an alternative policy (retain and retry) would need different handling of
   partially eligible queues. The chosen policy is applied consistently at
   request time and promotion time.
8. **No request idempotency keys or audit history.** Duplicate active requests
   are detected by learner ID only; there is no persisted history of requests,
   drops, promotions, or actor/time metadata.
9. **No separate human review.** The package was produced by an AI agent in
   one session; the executed suites provide verification evidence, but the
   candidate should personally review the service and tests and be able to
   explain the lock scope and policy decisions before submission.
10. **Rubric unavailable.** The referenced `Course-Registration-Rubric-Score.md`
    was not supplied with the brief, so no scorecard ratings are claimed here.
