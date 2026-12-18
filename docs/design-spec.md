# Design Specification — One-Offering Enrollment, Drop, and FIFO Waitlist

A bounded **Java 25 (LTS)** slice implementing enrollment, dropping, and FIFO
waitlist promotion for **one course offering** with an in-memory store. There is
no frontend, web server, database, identity provider, or deployment setup.

## 1. Scope and service boundary

`EnrollmentService` owns the active enrollment and waitlist state for exactly
one `CourseOffering` for the lifetime of the instance.

| Operation | Input | Result |
|---|---|---|
| `enroll(learnerId)` | learner identifier | enrolled, waitlisted, duplicate, prerequisite failure, or invalid request |
| `drop(learnerId)` | learner identifier | dropped, dropped-and-promoted, waitlist-cancelled, not enrolled, or invalid request |
| `snapshot()` | none | immutable view of enrollment, waitlist, capacity, offering ID |

The boundary is an application service, not a registration product. The CLI
(`RegistrationCli`) is a thin demonstration front end; no HTTP endpoints exist.
Its `demo` scenario walks all ten outcomes and the key policies end to end —
FIFO promotion, duplicate idempotency, mid-queue cancellation, an eligibility
lapse that removes an ineligible queue head and promotes the next eligible
learner (and a second lapse where the walked queue empties and the seat stays
vacant), a vacant seat that stays vacant for ineligible requesters, blank-ID
rejection (contrasted with whitespace-normalized duplicates), re-enrolment
into a freed seat, and re-enrolment queueing behind a full offering.

Capacity is an immutable offering attribute set at construction (§3.1) — not
a configurable policy — and the service enforces the generic §4 invariant
(`0 <= enrolledCount <= capacity`) for any positive value; the demo's
capacity-2 offering is a deliberate choice for a compact walkthrough, and
the suite exercises capacities 1, 2, 3, 5, and 30. Eligibility and FIFO
ordering remain fixed policies (§9).

## 2. Data and prerequisite design

- **`CourseOffering`** — immutable record: offering ID, positive capacity, and
  an immutable set of required prerequisite identifiers. Capacity and
  prerequisites never change after construction. Required prerequisite
  identifiers are normalized with `strip()` at construction — the same rule
  the registry applies when storing completions — so a padded requirement
  (`" ALG101 "`) matches a canonical completion (`"ALG101"`), and whitespace
  variants of one identifier collapse into a single requirement.
- **`PrerequisiteRegistry`** — interface to the prerequisite source of truth.
  The service asks it whether a learner is eligible *for this offering* at the
  moment of the call.
- **`InMemoryPrerequisiteRegistry`** — minimal example implementation mapping
  learner IDs to an **immutable snapshot** of their completed prerequisite
  identifiers, backed by a concurrent map. Every write replaces a learner's
  whole set atomically (`ConcurrentMap.compute` building `Set.copyOf`), and
  every eligibility query performs **one `get()`** and evaluates `containsAll`
  against that single snapshot. One eligibility decision therefore observes
  one consistent state — never a torn view across multiple prerequisites. This
  is per-learner atomicity within one JVM, **not** a distributed transaction
  across prerequisite sources: "current" means *the latest snapshot this
  registry has committed when the service asks*, and a real deployment would
  still need a transactional boundary spanning the prerequisite source and the
  enrollment store. It is illustrative, not a student information system.
- **`EnrollmentService`** — stores enrolled learner IDs in insertion order
  (`LinkedHashSet`) and waitlisted learner IDs in FIFO order (`ArrayDeque`).
- **`EnrollmentSnapshot`** — immutable defensive copy taken under the
  instance monitor;
  callers cannot mutate service state through it.
- IDs are stripped of Unicode whitespace at the service boundary
  (`String.strip()`, which matches the `isBlank()` semantics used by
  `CourseOffering` and the registry validators), must not be null or blank, and
  are case-sensitive after stripping. The in-memory registry applies the same
  `strip()` rule at its own entry points, so both boundaries agree on learner
  identity (a completion recorded for `" L1 "` is found for `"L1"`).
  ASCII- and Unicode-whitespace-only IDs
  are rejected as `INVALID_REQUEST`. A non-breaking-space-prefixed ID is *not*
  Java whitespace, is not stripped, and therefore remains a distinct identity —
  pinned by a characterization test so changing trim semantics later is a
  conscious decision.

Eligibility is checked **twice**: when the learner initially requests a place,
and again immediately before promotion. This is deliberate — prerequisite
state can change while a learner waits. An ineligible learner cannot newly
enter the queue. "Current" for a lookup means the registry's latest committed
per-learner snapshot at the moment of the call (see §2); the service never
treats a lookup failure as an eligibility failure.

## 3. Assumptions and waitlist policy

1. The service instance represents one offering for its lifetime; capacity and
   required prerequisites do not change after construction.
2. Prerequisite completion can change; the registry returns the current status
   at the time it is called.
3. A learner can have only one *active* membership: enrolled or waitlisted,
   never both, and never duplicated within either collection. After a
   successful drop or cancellation the learner may submit a new request. This
   interprets "enroll only once" as one active registration rather than a
   permanent ban after a historical drop.
4. Only learners who meet prerequisites at request time can enroll or join the
   waitlist. An offering with an **empty required-prerequisite set** treats
   every learner as eligible, even one with no registry record at all (vacuous
   truth) — a rule the expanded test suite forced into the open and which is
   now applied consistently.
5. **Promotion policy.** When a seat becomes available, the service examines
   waitlisted learners in FIFO order. Eligibility is revalidated using the
   learner's current prerequisite records.
   Ineligible learners encountered during traversal are **permanently removed**
   from the waitlist. The first eligible learner is promoted into the available
   seat. Remaining eligible learners retain their original relative order.
   If no eligible learner remains, the seat stays vacant.
6. A learner removed for failing eligibility must submit a new enrollment
   request after completing the missing prerequisites. Completing a
   prerequisite *after* removal does not restore the previous queue position —
   the new request goes to the tail. Completing one *before* a seat opens (while
   still queued) preserves the original position.
7. Prerequisite changes never automatically revoke an existing enrollment;
   eligibility is evaluated at enrollment time and again at promotion time only.
8. Dropping a waitlisted learner cancels that waitlist request and does not
   affect enrolled capacity. Dropping an unknown or already-dropped learner
   returns `NOT_ENROLLED`.
9. FIFO order means the order in which requests are accepted by this service's
   serialized state transition (lock acquisition order). It is not a guarantee
   about client request timestamps before requests reach the service.

### Worked example of consequence A

| Queue position | Learner | Current eligibility |
|---|---|---|
| 1 | L1 | ineligible |
| 2 | L2 | eligible |
| 3 | L3 | eligible |

Seat opens → L1 removed permanently, L2 promoted, L3 keeps its position.

## 4. Enrollment and capacity invariants

For every service state:

- `0 <= enrolledCount <= capacity`; `availableSeats = capacity - enrolledCount`.
- An identifier appears at most once across the union of enrolled and
  waitlisted learners.
- No learner is enrolled or queued unless they passed the prerequisite check
  at request time.
- The waitlist preserves accepted-request order among learners not yet removed
  or promoted.
- A successful drop of an enrolled learner reduces enrollment by one, then
  promotes eligible learners in FIFO order while seats remain — normally
  exactly one, because a drop frees one seat. Only a failure-recovery state
  that has accumulated several vacancies promotes more in one operation.
- A promotion consumes one newly available seat; it can never raise enrollment
  above capacity.
- Invalid requests, duplicate requests, unknown drops, and repeated drops do
  not mutate state.
- `snapshot()` returns defensive immutable lists.

## 5. State transitions

**Enrollment**

1. Validate and trim the learner ID; return `INVALID_REQUEST` if null/blank.
2. In a `synchronized` method (holding the instance monitor), return a
   duplicate outcome
   (`ALREADY_ENROLLED` / `ALREADY_WAITLISTED`) if the learner already holds an
   active membership — checked *before* any mutation.
3. Check prerequisites. Return `PREREQUISITE_NOT_MET` without mutation when
   false. (Eligibility is checked before capacity, so an ineligible learner is
   rejected even when seats are free.)
4. **Queue self-heal.** If the queue is non-empty while a seat is open — a
   state only reachable after a failed promotion lookup (see below) — drain
   eligible queue heads first, filling **every** accumulated vacancy from the
   queue, so a new request can never jump the queue. With
   an empty queue this step is a no-op and normal behavior is unchanged. If
   this drain's lookup throws, the exception propagates with the same
   partial-walk semantics as a failed lookup during `drop`.
5. If capacity is available, add to enrollment (`ENROLLED`); otherwise append
   to the tail of the waitlist (`WAITLISTED`).

**Drop and promotion**

1. Validate and trim the learner ID.
2. In a `synchronized` method (holding the instance monitor), first check
   whether the learner is waitlisted. If
   so, remove that queue entry and return `WAITLIST_CANCELLED`.
3. Otherwise remove the learner from enrollment. If absent, return
   `NOT_ENROLLED` without mutation.
4. While a seat is available and the queue is non-empty, inspect the head and
   recheck eligibility. Remove an ineligible head permanently and continue.
   Promote eligible learners in FIFO order while seats remain — normally
   exactly one, since this drop freed one seat; a recovery state with several
   open vacancies is drained in full. Stop when the offering is full or the
   queue is exhausted.
5. Return `DROPPED_AND_PROMOTED` (carrying the **first** promoted learner ID)
   when at least one learner was promoted; otherwise `DROPPED`, leaving the
   seat open. When an operation promotes several learners, the result reports
   the first (FIFO) and the snapshot shows the full effect.

**Lookup failure during promotion.** The eligibility lookup is evaluated
*before* the queue head is removed. If the registry throws, the already-removed
enrolled learner stays dropped, the inspected candidate remains at the head of
the queue, the seat remains open, and the caller sees the lookup failure. The
service deliberately does **not** silently treat lookup failure as
ineligibility.

**The walk is not transactional.** A promotion walk that has already promoted
learners or removed ineligible heads before a *later* candidate's lookup
throws keeps that progress: the completed promotions and removals remain
applied, only the failing candidate stays queued and the seat it would have
taken stays open, and the exception propagates to the caller. This is a
conscious in-memory trade-off (no rollback machinery in a bounded slice), not
an accident — pinned by
`partialPromotionProgressRemainsCommittedWhenALaterLookupThrows`.

**Recovery from that state.** The anomalous "open seat + non-empty queue"
state repairs itself on the next valid request. On the next **valid,
non-duplicate enrollment request that passes prerequisite validation**, the
service drains the existing eligible queue (step 4 above) — filling
**every** accumulated vacancy from the queue, however many failed lookups
left seats open — *before* deciding whether the caller receives a seat or
joins the tail. Rejected requests (invalid, duplicate, or ineligible) never
reach the self-heal, which is safe because they mutate nothing. A queued
learner's
own repeat request returns `ALREADY_WAITLISTED` without mutation, because the
duplicate check precedes the self-heal. A subsequent `drop` drains the same
backlog: it fills the pre-existing vacancy as well as the seat it just freed.
FIFO is therefore never bypassed, even across
failures. (Before these rules existed, a newcomer could take an open seat
while the queue head starved — and with two accumulated vacancies only one
queued learner was promoted — the regression tests
`openSeatAfterFailedPromotionIsFilledFromQueueBeforeNewcomers`,
`twoVacanciesFromFailedDropsAreBothFilledFromQueueBeforeANewcomer`, and
`dropDrainsAnAccumulatedBacklogNotJustTheSeatItFrees` pin the
correct behavior and fail against the pre-fix implementation.)

## 6. Concurrency and persistence

Every read or mutation of enrollment/waitlist state happens inside a
`synchronized` method on the `EnrollmentService` instance — i.e. under that
instance's intrinsic monitor. The critical section covers duplicate checks,
capacity checks, queue insertion/removal, the prerequisite re-check during
promotion, and state snapshots. This gives serialized, linearizable state
transitions within one `EnrollmentService` instance in one JVM. The in-memory
prerequisite registry uses a concurrent map for its own data.

**Sole-owner condition:** the service instance must be the only owner of the
offering's mutable state. Never construct multiple service instances that
independently manage the same offering — the intrinsic monitor only
serializes access within one instance. No mutable collection is exposed
through any accessor; snapshots return immutable copies (`List.copyOf`).

This does not coordinate multiple service instances or multiple JVMs, and it is
not a substitute for a database transaction, row lock, or distributed lock in a
deployed multi-instance service. A production implementation would use a
transactional persistence boundary, enforce active-membership uniqueness in
storage, and lock the offering/registration rows while making capacity and
promotion decisions.

The prerequisite lookup is called while holding the instance monitor (inside a
`synchronized` method) so eligibility and the promotion decision are part of
the same local transition. In production that lookup should be a bounded
local/transactional read rather than a slow remote call. Because the monitor
is reentrant, the promotion walk additionally re-validates that its candidate
is still the queue head after the lookup returns and re-checks capacity before
enrolling — so even a registry that (mis)uses reentrancy to call back into the
service cannot exceed capacity or create dual membership. Registries are still
expected *not* to reenter; these guards are defense-in-depth.

**Persistence:** none — in-memory state is intentional for this bounded
exercise (see `docs/limitations.md`).

## 7. API result semantics

| Outcome | Meaning |
|---|---|
| `ENROLLED` | Learner took an available seat |
| `WAITLISTED` | Offering was full; learner was appended to the queue |
| `ALREADY_ENROLLED` | Duplicate request for an active enrollment |
| `ALREADY_WAITLISTED` | Duplicate request for an active waitlist entry |
| `PREREQUISITE_NOT_MET` | Learner did not meet prerequisites at request time; no state changed |
| `DROPPED` | Enrolled learner removed; no eligible promotion occurred |
| `DROPPED_AND_PROMOTED` | Learner removed and at least one eligible learner promoted (result carries the **first** promoted ID; recovery states can promote more — see §5) |
| `WAITLIST_CANCELLED` | Learner's waitlist entry removed; capacity unaffected |
| `NOT_ENROLLED` | Learner was neither enrolled nor waitlisted; no state changed |
| `INVALID_REQUEST` | Learner ID was null or blank; no state changed |

Expected failures are values, not exceptions. The only exceptions the service
throws are programming errors: null arguments, invalid offering construction,
or a failing prerequisite lookup propagated to the caller.

## 8. Complexity

Let `E` be enrolled learners, `W` waitlisted learners, and `k` the candidates
inspected during one promotion walk. Enrolled membership checks are expected
`O(1)` (`LinkedHashSet` hashing); waitlist membership checks and cancellation
of an arbitrary entry are `O(W)` (`ArrayDeque` traversal). Enrollment
insertion, queue append, and queue-head removal are `O(1)` amortized. A
promotion walk removes ineligible heads and promotes while seats remain, so it
is `O(k)` with `k <= W`. The data-structure choices favor transparent FIFO
behavior over scale — a hash index over the queue or a persistent registration
table would be appropriate at larger sizes and are unnecessary here.

## 9. Deliberate non-goals

No frontend, course catalog, multi-course/term support, payment,
authentication, waitlist priority policy, configurable eligibility policy,
deployment, database, notifications, administrative override, request
idempotency keys, or audit history.
