# Course Offering Enrollment and FIFO Waitlist

A bounded **Java 25 (LTS)** implementation of enrollment, dropping, and FIFO
waitlist promotion for one course offering. It uses an in-memory prerequisite
registry and in-memory service state; there is no frontend, web server,
database, identity provider, or deployment setup.

## Requirements

- **JDK 25 or newer** (all scripts compile with `javac --release 25`; no
  preview features). The scripts resolve the JDK via `scripts/common.sh`:
  `JAVA_HOME` first (Linux reviewers/CI), then macOS
  `/usr/libexec/java_home -v 25`, then `PATH`.
- **curl** only if pinned jars need downloading (the first run of
  `./scripts/test.sh` or `./scripts/coverage.sh` fetches the JUnit jar — and,
  for coverage, the JaCoCo jars — from Maven Central and verifies each against
  a pinned SHA-256 checksum).
- Maven and Gradle are **not** required.

## Run the tests

From this directory:

```sh
./scripts/test.sh
```

Compiles the production sources and the JUnit 6 test suite with the project
JDK, verifies the pinned `lib/junit-platform-console-standalone-6.1.3.jar`
against a pinned SHA-256 checksum (downloading it from Maven Central if
missing), and executes 108 JUnit tests. Exits non-zero if compilation or any
test fails. The jar is not committed; `.gitignore` excludes it.

Zero-dependency alternative (no downloads, plain `javac` only):

```sh
./scripts/acceptance.sh
```

Executes 21 acceptance checks covering the core acceptance behaviors,
including the two
concurrency checks and the failure-semantics checks.

## Measure coverage

```sh
./scripts/coverage.sh
```

Runs the JUnit suite under a pinned, checksum-verified JaCoCo 0.8.16 agent and
prints a per-class line/branch coverage summary (HTML report in
`coverage/report.html`). Current result: **96.2% line / 97.0% branch**. The
uncovered remainder is the CLI's `System.exit(2)` argument-error paths (these
*are* exercised by subprocess tests, but a child JVM is not instrumented by the
parent's JaCoCo agent — including the exact-arity checks that only exit in a
subprocess) plus one deliberately defense-in-depth capacity guard in
the promotion walk that is reachable only through a registry reentering the
service mid-lookup.

## Run the demonstration

```sh
./scripts/demo.sh
```

Creates a two-seat offering (CS101-2026, prerequisite ALG101), enrolls two
learners, queues four more in FIFO order, then walks the full policy set:
duplicate enrollment and duplicate waitlist joins, FIFO promotion on drop,
mid-queue cancellation (relative order preserved), an ineligible request
rejected even while the offering is full, an eligibility lapse that removes
the ineligible queue head and promotes the next eligible learner, a drop with
no eligible candidate leaving the seat vacant, blank-ID rejection
(contrasted with a whitespace-padded duplicate that normalizes to the same
learner), re-enrolment after a successful drop taking the vacant seat, a
dropped learner re-joining a full offering by queueing, and a second
eligibility lapse that empties a non-empty queue so the freed seat stays
vacant — printing a snapshot after each state-changing step. Both promotion
outcomes appear: an eligible learner promoted, or nobody eligible and
capacity deliberately unused. All ten documented outcomes appear in the
output.

Capacity 2 is a deliberate demo choice for a compact walkthrough — not a
design assumption. Capacity is an immutable offering attribute set at
construction (not a configurable policy); the service enforces generic
capacity management for any positive value (suite-tested at 1, 2, 3, 5, and
30). Eligibility and FIFO ordering remain fixed policies.

The CLI can also be run directly after compiling:

```sh
javac --release 25 -d build $(find src/main/java -name '*.java')
java -cp build registration.RegistrationCli demo
java -cp build registration.RegistrationCli status
```

## Layout

```
scripts/common.sh       shared JDK 25+ resolution (JAVA_HOME / java_home / PATH)
scripts/test.sh         JUnit 6 runner (pinned + checksummed jar)
scripts/acceptance.sh   dependency-free acceptance runner
scripts/coverage.sh     JaCoCo coverage measurement (pinned + checksummed jars)
scripts/demo.sh         CLI demonstration
src/main/java/registration/   production sources
src/test/java/registration/   JUnit suite + dependency-free acceptance runner
docs/design-spec.md    design specification (boundary, invariants, policy, concurrency)
docs/ai-use-record.md  AI prompts/responses, dispositions, verification evidence
docs/limitations.md    limitations and follow-up risks
PLAN.md                approved implementation plan
```

## Key policy (full text in `docs/design-spec.md`)

- Eligibility is checked when a request is accepted **and** revalidated
  immediately before promotion.
- When a seat opens, the queue is walked in FIFO order: ineligible learners
  are **permanently removed**, eligible learners are promoted while seats
  remain (a normal drop frees one seat and promotes exactly one; a
  failure-recovery state with several vacancies drains all of them), the
  remaining order is preserved, and the seat stays vacant if nobody is
  eligible. A removed learner must re-request after completing the missing
  prerequisites.
- One *active* membership per learner (enrolled XOR waitlisted); duplicates
  return explicit outcomes without mutating state.
- All state transitions are serialized by one intrinsic monitor
  (`synchronized` methods; one service instance owns the offering's mutable
  state — one JVM).

## Verification

- `./scripts/test.sh` — 108/108 JUnit tests pass.
- `./scripts/acceptance.sh` — 21/21 acceptance checks pass.
- `./scripts/coverage.sh` — 96.2% line / 97.0% branch coverage.
- `./scripts/demo.sh` — scripted end-to-end demonstration covering all ten
  outcomes (14 steps: FIFO promotion, duplicates, mid-queue cancellation,
  eligibility lapse → skip-and-remove, vacant seat, re-enrolment).
- All eight review-driven regression tests from the first cycle were executed
  against the pre-fix sources (commit `1762e9a`): **8/8 failed there**. The
  nine regression tests from the first external-review cycle were executed
  against the then-current sources (commit `3d05aab`): **9/9 failed there**
  (the torn-snapshot stress test observed 530 false-positive eligibility
  reads) — evidence the tests genuinely detect the defects they guard.

See `docs/ai-use-record.md` for the recorded prompts, AI dispositions
(accepted/edited/rejected), and full command outputs.
