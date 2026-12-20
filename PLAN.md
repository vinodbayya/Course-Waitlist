# Implementation Plan (v5, frozen)

Bounded **Java 25 LTS** implementation of enrollment, drop, and FIFO waitlist
promotion for **one course offering**, with an in-memory store. No frontend,
web server, database, identity provider, or deployment setup.

## v5 decisions — Java 25 migration (frozen)

| Component | Final choice |
|---|---|
| JDK | Corretto 25 (25.0.5.1 LTS) in `~/Library/Java/JavaVirtualMachines`; resolved by `scripts/common.sh` (`JAVA_HOME` → macOS `java_home -v 25` → `PATH`) |
| Language level | `javac --release 25`, `-Xlint:all -Werror`, **no preview features** |
| Synchronization | `synchronized` methods on `EnrollmentService` (single intrinsic monitor); sole-owner condition documented in design-spec §6; no mutable collections exposed |
| Eligibility design | **Kept `PrerequisiteRegistry`** (candidate decision) — dynamic eligibility already implemented via registry revalidation at promotion; the two requested focused tests already exist and pass |
| Concurrency tests | `Executors.newVirtualThreadPerTaskExecutor()` + `CountDownLatch` start barrier + `Future.get(timeout)`; scenarios unchanged |
| Test framework | **JUnit 6.1.3** (`junit-platform-console-standalone:6.1.3`), SHA-256 `e62b96ac475dbcde8599ea905d088f65d90778f86e259b856a49fa5c4ea256ec` verified against Maven Central's SHA-1 |
| Runners | Both: `scripts/test.sh` (JUnit) + `scripts/acceptance.sh` (dependency-free) + `scripts/demo.sh` |
| Records | `CourseOffering`/`EnrollmentResult`/`EnrollmentSnapshot` already defensively copied (`Set.copyOf`/`List.copyOf`) — no change required |
| Git | `git init` + initial commit; `lib/*.jar` and `build/` gitignored |

## Decisions

| Topic | Decision |
|---|---|
| Stack | **Java 25 LTS target (`javac --release 25`)** — was Java 17/21 at v3; migrated per v5 above |
| Test runners | **Both**: pinned + SHA-256-verified **JUnit 6.1.3** suite (`scripts/test.sh`) **and** zero-dependency acceptance runner (`scripts/acceptance.sh`) — both executed here |
| Eligibility design | `PrerequisiteRegistry` interface; service asks it for *current* eligibility at request time and again at promotion time |
| Waitlist cancellation | **In scope**: `drop()` on a waitlisted learner returns `WAITLIST_CANCELLED` |
| Membership rule | One *active* membership (enrolled XOR waitlisted); re-enrollment allowed after a successful drop |
| Eligibility policy | Ineligible learner at queue head during promotion traversal is **permanently removed**; first eligible learner promoted; remaining order preserved; seat stays vacant if none eligible; removed learner must re-request |
| Concurrency | Single intrinsic monitor (`synchronized`) per service instance; virtual threads in concurrency tests; sequential FIFO test separate from concurrency tests (no order assertions under concurrency) |
| Reference material | Pasted reference submission used as a **reference to learn from**; decisions attributed honestly in `docs/ai-use-record.md` |

## Layout

```
charles-schwab/
├── PLAN.md
├── README.md                          setup, run, test commands, limitations summary
├── scripts/
│   ├── common.sh                     shared JDK 25+ resolution, version-parser self-test,
│   │                                 pinned JUnit fetch+SHA-256 (ensure_junit_jar)
│   ├── test.sh                        pinned+checksummed JUnit 6 runner (primary)
│   ├── acceptance.sh                  zero-dependency javac --release 25 runner
│   ├── coverage.sh                    pinned+checksummed JaCoCo coverage measurement
│   └── demo.sh                        CLI demonstration
├── docs/
│   ├── design-spec.md
│   ├── ai-use-record.md
│   └── limitations.md
├── lib/.gitkeep                       JARs downloaded, not committed
└── src/
    ├── main/java/registration/
    │   ├── CourseOffering.java            immutable: id, positive capacity, required prereqs
    │   ├── PrerequisiteRegistry.java      interface: current eligibility boundary
    │   ├── InMemoryPrerequisiteRegistry.java
    │   ├── EnrollmentService.java         enroll / drop / snapshot, synchronized on the instance monitor
    │   ├── EnrollmentOutcome.java         ENROLLED, WAITLISTED, ALREADY_ENROLLED,
    │   │                                  ALREADY_WAITLISTED, PREREQUISITE_NOT_MET,
    │   │                                  DROPPED, DROPPED_AND_PROMOTED,
    │   │                                  WAITLIST_CANCELLED, NOT_ENROLLED, INVALID_REQUEST
    │   ├── EnrollmentResult.java          outcome + promotedLearnerId
    │   ├── EnrollmentSnapshot.java        defensive immutable snapshot
    │   └── RegistrationCli.java           thin CLI + demo scenario
    └── test/java/registration/
        ├── EnrollmentServiceTest.java     JUnit 6, functional + failure-recovery cases
        ├── ConcurrencyTest.java           JUnit 6, virtual threads + CountDownLatch
        ├── CourseOfferingTest.java        JUnit 6, offering validation/immutability
        ├── EnrollmentResultTest.java      JUnit 6, factories + constructor invariants
        ├── EnrollmentSnapshotTest.java    JUnit 6, snapshot validation/immutability
        ├── InMemoryPrerequisiteRegistryTest.java  JUnit 6, eligibility semantics
        ├── RegistrationCliTest.java       JUnit 6, in-process output + subprocess exit codes
        └── AcceptanceSelfTest.java        dependency-free runner's checks
```

## Policy wording (goes verbatim into design-spec.md)

> When a seat becomes available, the service examines waitlisted learners in FIFO order. Eligibility is revalidated using the learner's current prerequisite records.
>
> Ineligible learners encountered during traversal are permanently removed from the waitlist. The first eligible learner is promoted into the available seat. Remaining eligible learners retain their original relative order.
>
> If no eligible learner remains, the seat stays vacant.
>
> A learner removed for failing eligibility must submit a new enrollment request after completing the missing prerequisites.

Consequences documented:
- **A.** Eligibility can change while waiting: queue `[L1 ineligible, L2 ok, L3 ok]` → seat opens → L1 removed, L2 promoted, L3 keeps order.
- **B.** Becoming eligible again *before* removal preserves original FIFO position; completing a prerequisite *after* removal does **not** restore position (new request goes to the tail).
- **C.** Prerequisite changes never revoke an existing enrollment; eligibility is evaluated at enrollment time and again at promotion time.

Other precise definitions:
- **FIFO** = order in which requests are accepted by the service's serialized state transition (lock acquisition order), not client timestamps.
- **Promotion failure semantics**: eligibility lookup happens *before* removing the queue head; if the registry throws, the drop stays applied, the candidate stays at head, the seat stays open, and the caller sees the error — never silently treated as ineligibility.

## Invariants

- `0 <= enrolledCount <= capacity`; `availableSeats = capacity - enrolledCount`
- An identifier appears at most once across the union of enrolled and waitlisted
- No learner enrolled/queued unless they passed the prerequisite check at request time
- Waitlist preserves accepted-request order among learners not yet removed or promoted
- A successful drop of an enrolled learner reduces enrollment by one, then promotes at most one eligible learner
- Invalid, duplicate, unknown, and repeated-drop requests do not mutate state
- `snapshot()` returns defensive immutable lists

## Test coverage

**Functional (JUnit + acceptance runner):** available capacity · full capacity → waitlist · duplicate enroll · duplicate waitlist join · sequential FIFO exact order · prereq failure at request · ineligible head removed + next promoted (incl. multiple consecutive ineligible heads) · eligibility update preserves queue position · removed-for-ineligibility does not restore position · re-enrollment after drop · invalid/null/blank IDs (ASCII + Unicode whitespace) · unknown drop · repeated drop · waitlist cancellation (incl. mid-queue) · seat vacancy when no eligible learner · snapshot immutability · registry-throws-during-promotion semantics + post-failure recovery (queue never bypassed, incl. **multiple accumulated vacancies drained in full before a newcomer / by a later drop**) · **partial promotion progress committed when a later lookup throws (non-transactional walk)** · check ordering (duplicate before eligibility) · drop/cancel of an learner whose eligibility lapsed · value-object validation (offering, result, snapshot incl. **cross-field invariants: positive capacity, blank IDs, duplicates, dual membership**) · **offering↔registry normalization parity (padded requirement matches canonical completion; whitespace variants collapse)** · registry ID normalization parity (padded IDs) · CLI output + subprocess exit codes (incl. **surplus-argument arity**).

**Concurrency (split, no order assertions):**
1. 50 distinct learners, capacity 5, `ExecutorService` + `CountDownLatch` → exactly 5 enrolled, 45 waitlisted, no duplicate IDs, no overlap, all 50 accounted for.
2. Concurrent duplicate enrollment of one learner → exactly one registration.
3. Concurrent duplicate waitlist joins (offering full) → exactly one queue entry.
4. Concurrent drops → every queued learner promoted exactly once.
5. Concurrent snapshots never observe more than capacity.
6. Mixed concurrent enrolls + drops → safety invariants only (capacity, uniqueness, exclusivity, accounting).
7. Concurrent duplicate drops of the same learner → exactly one state change.
8. Concurrent duplicate cancellations of the same queued learner → exactly one removal.
9. Eligibility mutation racing a promotion walk → safety invariants hold (membership safety, not eligibility-decision consistency — see 11).
10. Mixed whitespace forms of one learner racing → exactly one registration.
11. Multi-prerequisite torn-snapshot race: writer flips `{A}` ↔ `{B}` (never both) while readers evaluate `{A,B}` → eligibility is never observed true.

## AI-use record activities (AC 7)

1. Plan decomposition & design review (this session) — with accept/edit/reject dispositions.
2. Analysis of the pasted reference submission — adopted/edited/rejected items listed, attribution noted.
3. Implementation scaffolding — code authored with AI assistance in this session; verified by both suites.
4. Test-case generation & edge-case review.
5. Java 25 LTS + JUnit 6.1.3 migration.
6. Test coverage increase (JaCoCo baseline → new tests → re-measure).
7. Independent senior code review (fresh-context subagent, read-only) — P0–P3 findings table.
8. Adversarial test-scenario review (fresh-context subagent, read-only) — defect-oriented scenarios.
9. Triage + fix cycle — accepted findings fixed with regression tests; 8/8 regression tests proven to fail against pre-fix sources.
10. External independent code review (outside this session, read-only) — F-01…F-08 + packaging; triage, fixes, 9/9 regression tests proven to fail against the pre-fix sources.
11. Second external deep code review (read-only, broader scope) — F-01…F-05 + hardening; 5/5 defect-detecting tests proven to fail against pre-fix sources, F-05 contract test pinned by design.
12. Demo-coverage enhancement (user reviewed the proposed extension against the actual code; approved with four adjustments, all adopted) — demo now walks all 10 outcomes and six previously *undemonstrated* CLI scenarios; demonstration enhancement, not a defect fix; no pre-fix probe applies.
13. Generic-capacity boundary test + clarification (external feedback on the demo's capacity-2 configuration; recommendation partially pre-satisfied — capacity 1/2/3/5 + 0/negative already covered) — one capacity-30/32-learner FIFO test, doc lines stating capacity is an immutable attribute not a configurable policy, no production change.
14. Demo tail: whitespace-normalized duplicate ID + re-enrolment into the waitlist when full (both already unit-tested, previously *undemonstrated* in the CLI demo) — two lines appended after the approved 14 steps, final state now `waitlistedLearners=[ASHA]`; demonstration enhancement, not a defect fix; candidates triaged and rejections recorded in Activity 14.
15. Demo: vacancy when nobody in the queue is eligible (external recommendation: "add only the vacant-seat scenario"; distinction from the existing empty-queue vacancy verified against `promoteFromWaitlist()` first) — revocation + walked-queue `DROPPED` appended, both promotion outcomes now shown, final state `[CARA]`/`[]`; demonstration enhancement, not a defect fix; other reviewer candidates (repeated cancellation, revoke-restore, consecutive heads, capacity-30, simultaneous drops, snapshot mutation, empty prereqs) recorded as tests/JShell-only, none added.
16. AI-tools attribution + prompt-level evidence — "AI Tools and Their Contributions" section added near the top of the record (ChatGPT GPT-6: plan review and independent external reviews; OpenCode CLI MiMo-V2.6-Flash: planning production and implementation); every activity now carries an explicit tool label and a condensed prompt / AI response summary / disposition block (AC 7); review-boundary wording updated to the two-tool reality. Documentation-only; no code, tests, or numbers affected.

No secrets in prompts. No claim of "AI wrote it" for code written independently, or vice versa.

## Execution phases

| Phase | Work | Status |
|---|---|---|
| 1 | Scaffold, both test scripts (pinned JAR + checksum) | done |
| 2 | Models, registry, service, outcomes, snapshot, CLI | done |
| 3 | Record AI activities in `docs/ai-use-record.md` | done |
| 4 | Tests; run both suites green | done — 21 acceptance checks, 108 JUnit tests |
| 5 | CLI demo run, capture output | done — extended in phase 11 to all 10 outcomes |
| 6 | design-spec, ai-use-record, limitations, README | done |
| 7 | Coverage measurement + increase (JaCoCo) | done — 59.1% → 96.2% line |
| 8 | Independent + adversarial review, triage, fixes | done — P1/P2/P3 findings fixed, both suites green |
| 9 | External review F-01…F-08 triage + fixes | done — full drain, atomic registry snapshots, arity/timeout/validation hardening, 9/9 probe failures, both suites green |
| 10 | Second external review F-01…F-05 + hardening | done — normalization parity, bounded concurrency helper, snapshot invariants, doc contracts, 5/5 probe failures, both suites green |
| 11 | Demo-coverage enhancement (user-reviewed proposal) | done — 14-step scenario, 10/10 outcomes, 7 new acceptance checks, measured 96.1% line / 97.0% branch, both suites green |
| 12 | Generic-capacity boundary test + clarification (external feedback) | done — capacity-30/32-learner FIFO test (108 JUnit), doc lines on immutable capacity vs. fixed policies, both suites green |
| 13 | Demo tail: normalization + re-enrolment-into-queue | done — 2 lines appended after the approved 14 steps, 108 JUnit / 21 acceptance, measured 96.1% line / 97.0% branch |
| 14 | Demo: vacancy when nobody in the queue is eligible (external recommendation, "add only this") | done — 2 steps appended (revocation → walked-queue vacancy), both promotion outcomes shown, 108 JUnit / 21 acceptance, measured 96.2% line / 97.0% branch |

## Out of scope

No database, Spring Boot, REST endpoints, Docker, frontend, course catalog, payments, identity integration, multi-term registration, configurable policy engine, deployment.
