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
│   ├── common.sh                     shared JDK 25+ resolution
│   ├── test.sh                        pinned+checksummed JUnit 6 runner (primary)
│   ├── acceptance.sh                  zero-dependency javac --release 25 runner
│   └── demo.sh                        CLI demonstration
├── docs/
│   ├── design-spec.md
│   ├── ai-use-record.md
│   └── limitations.md
├── lib/.gitkeep                       JAR downloaded, not committed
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
        ├── EnrollmentServiceTest.java     JUnit 6, all functional cases
        ├── ConcurrencyTest.java           JUnit 6, virtual threads + CountDownLatch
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

**Functional (JUnit + acceptance runner):** available capacity · full capacity → waitlist · duplicate enroll · duplicate waitlist join · sequential FIFO exact order · prereq failure at request · ineligible head removed + next promoted · eligibility update preserves queue position · removed-for-ineligibility does not restore position · re-enrollment after drop · invalid/null/blank IDs · unknown drop · repeated drop · waitlist cancellation · seat vacancy when no eligible learner · snapshot immutability · registry-throws-during-promotion semantics · offering validation.

**Concurrency (split, no order assertions):**
1. 50 distinct learners, capacity 5, `ExecutorService` + `CountDownLatch` → exactly 5 enrolled, 45 waitlisted, no duplicate IDs, no overlap, all 50 accounted for.
2. Concurrent duplicate enrollment of one learner → exactly one registration.
3. Concurrent duplicate waitlist joins (offering full) → exactly one queue entry.

## AI-use record activities (AC 7)

1. Plan decomposition & design review (this session) — with accept/edit/reject dispositions.
2. Analysis of the pasted reference submission — adopted/edited/rejected items listed, attribution noted.
3. Implementation scaffolding — code authored with AI assistance in this session; verified by both suites.
4. Test-case generation & edge-case review.

No secrets in prompts. No claim of "AI wrote it" for code written independently, or vice versa.

## Execution phases

| Phase | Work | Status |
|---|---|---|
| 1 | Scaffold, both test scripts (pinned JAR + checksum) | done |
| 2 | Models, registry, service, outcomes, snapshot, CLI | done |
| 3 | Record AI activities in `docs/ai-use-record.md` | done |
| 4 | Tests; run both suites green | done — 16 acceptance checks, 62 JUnit tests |
| 5 | CLI demo run, capture output | done |
| 6 | design-spec, ai-use-record, limitations, README | done |

## Out of scope

No database, Spring Boot, REST endpoints, Docker, frontend, course catalog, payments, identity integration, multi-term registration, configurable policy engine, deployment.
