# AI Prompt and Use Record

This record documents every engineering activity where AI assisted this
submission: the prompt used, a summary of the AI response, whether each
suggestion was accepted, edited, or rejected, and how the resulting work was
verified. No credentials, secrets, or sensitive data were included in any
prompt.

**Disclosure:** the production code, tests, and documentation in this package
were written by an AI agent — OpenCode CLI running MiMo-V2.6-Flash — in this
working directory; the planning reviews and the independent external reviews
came from ChatGPT (GPT-6) (see *AI Tools and Their Contributions* below). The
candidate directed the work, approved the plan, supplied review feedback, and
the executed test suites below are the verification evidence. AI output was
not treated as verification on its own.

---

## AI Tools and Their Contributions

This submission used two AI tools with distinct, non-overlapping roles.

### 1.1 ChatGPT (GPT-6) — planning review and independent review

ChatGPT (GPT-6) reviewed the planning output and performed the independent
reviews of the delivered work. Representative prompt topics:

1. **Architecture review of the plan** — reproducible test setup with a
   pinned, checksummed test dependency; precise eligibility-policy wording;
   concurrency tests split into safety vs. FIFO verification; exact outcome
   enums; state encapsulation with immutable snapshots (Activity 2).
2. **Reference submission comparison** — what to borrow from a complete
   reference submission for the same assessment, and what conflicted with the
   agreed plan (Activity 3).
3. **Java 25 migration review** — toolchain (`--release 25`, no preview,
   `-Xlint:all -Werror`), `synchronized` under a documented sole-owner
   condition, virtual threads in concurrency tests, JUnit version pinning
   (Activity 5).
4. **Independent review of the delivered work** — two full read-only rounds
   against the submitted archive (Activities 10 and 11), plus the feedback
   rounds on the demo extension, the capacity framing, and the vacancy
   scenario (Activities 12, 13, 15).

Representative decisions accepted from these reviews: the **skip-and-remove**
promotion policy (an ineligible queue head is removed permanently and the next
eligible learner is promoted); **retaining `PrerequisiteRegistry`** instead of
a `Learner.updateLearner()` API; a **single promoted-learner ID on
`EnrollmentResult`**, present exactly when the outcome is
`DROPPED_AND_PROMOTED`; keeping the **CLI thin** (argument handling and demo
only — no policy logic in the CLI); and **incorporating the reviewers'
correctness issues together with regression tests** (every fixed finding
landed with a test, and pre-fix probes were run where a defect was being
detected).

### 1.2 OpenCode CLI (MiMo-V2.6-Flash) — implementation

The OpenCode CLI, running the MiMo-V2.6-Flash model, performed the
implementation: project scaffolding, the domain model (`CourseOffering`,
`EnrollmentResult`, `EnrollmentSnapshot`), `EnrollmentService` logic, the
prerequisite registry, both test suites and runners, defect fixes from every
triage cycle, the CLI demo, and all documentation (`PLAN.md`, `README.md`,
`docs/design-spec.md`, `docs/limitations.md`, and this record). Planning was
also produced in this tool (Activity 1) and then reviewed by ChatGPT.

### 1.3 Attribution summary

| Area | Tool |
|---|---|
| Planning and plan production | OpenCode CLI (MiMo-V2.6-Flash) |
| Plan review: architecture, reference comparison, migration review | ChatGPT (GPT-6) |
| Implementation, tests, defect fixes, demo, documentation | OpenCode CLI (MiMo-V2.6-Flash) |
| Fresh-context read-only reviews of the implementation (Activities 7–8) | OpenCode CLI (MiMo-V2.6-Flash) subagents |
| Independent review of the delivered archive, two rounds (Activities 10–11) | ChatGPT (GPT-6) |
| External feedback: demo extension, capacity framing, vacancy scenario (Activities 12, 13, 15) | ChatGPT (GPT-6) |

### 1.4 Transparency statement

Both tools' outputs were treated as suggestions, not as verification: every
adopted decision and every fixed finding was checked against the actual code,
and verification rests on the executed test suites recorded below. No
credentials, secrets, or sensitive data were included in any prompt.

---

## Activity 1 — Task decomposition and design planning

**Prompt (OpenCode CLI / MiMo-V2.6-Flash; condensed from the assessment
brief):** implement enrollment,
dropping, and FIFO waitlist promotion for one course offering; a learner may
enroll only once; when full, eligible learners join the waitlist; when a seat
opens promote the earliest eligible learner; state prerequisite and waitlist
assumptions including what happens when an ineligible learner reaches the
front; keep scope bounded; include design spec, tests, setup instructions, and
an AI-use record.

**AI response summary:**
- Proposed a single-offering application service with an in-memory store and a
  typed result enum instead of exceptions for expected failures.
- Proposed checking eligibility at request time *and* at promotion time.
- Proposed a single lock around all state transitions and immutable snapshots.
- Proposed splitting the test suite into sequential FIFO, concurrent distinct
  requests, and concurrent duplicate requests (not asserting queue order under
  concurrency, because submission order does not determine lock acquisition
  order).

**Disposition:**
- **Accepted:** one-offering service boundary; eligibility recheck at
  promotion; single lock; immutable snapshots; explicit outcome types; the
  three-way test split; sequential-only FIFO assertions.
- **Edited:** initially planned an `updateLearner()` API owning learner
  records inside the service; replaced with a `PrerequisiteRegistry`
  interface as the eligibility source of truth (see Activity 3). Initially
  planned a strict "drop only works on enrolled learners"; extended with
  `WAITLIST_CANCELLED` after review (Activity 2).
- **Rejected:** REST layer, frontend, database, multi-offering support,
  configurable policy engine — out of assessment scope.

**Files/decisions informed:** `PLAN.md`, service/result/snapshot class design,
test plan.

---

## Activity 2 — Architecture review of the plan

**Prompt (review produced in ChatGPT / GPT-6, submitted by the candidate):**
the candidate submitted a detailed architecture review of the
plan (reproducible test setup with a pinned + checksummed JUnit jar or a
zero-dependency runner; precise eligibility-policy wording; immutable `Learner`
record with `updateLearner()` under the same lock; concurrency tests split
into safety vs. FIFO verification with a 50-learner/capacity-5 scenario; exact
outcome enums; drop restricted to enrolled learners; state encapsulation with
immutable snapshots).

**AI response summary (the agent's assessment):**
- Accepted both test-runner options and added checksum pinning; flagged that
  the reference approach of shipping a JUnit suite that was never executed is
  a weakness, and committed to executing *both* suites here.
- Accepted the exact policy wording and the three consequences (position
  preserved while queued; not restored after removal; no enrollment
  revocation).
- Accepted the concurrency split (safety invariants only under concurrency;
  exact FIFO only sequentially).
- **Rejected** two elements after candidate decision: keeping `drop()`
  restricted to enrolled learners (candidate chose to include
  `WAITLIST_CANCELLED`), and the `Learner`/`updateLearner()` design (candidate
  chose `PrerequisiteRegistry`).

**Disposition:** **Accepted** with the two candidate-directed edits above;
resulting decisions recorded in `PLAN.md` (v3) and `docs/design-spec.md`.

**Verification:** every adopted decision has a corresponding executed test
(see evidence below).

---

## Activity 3 — Reference submission analysis

**Prompt (ChatGPT / GPT-6; condensed):** the candidate pasted a complete reference submission for the same
assessment (design spec, AI-use record, limitations, verification record) with
the instruction: "let me know do these add more context or not."

**AI response summary:** identified what to borrow (Java 17 `--release`
target, `PrerequisiteRegistry` interface, waitlist cancellation, the
"one active membership" re-enrollment assumption, promotion failure semantics,
FIFO-as-accepted-order wording, missing-rubric disclosure) and what conflicted
with the agreed plan (waitlist cancellation scope, eligibility design, test
runner strategy), then asked the candidate to decide.

**Disposition:**
- **Adopted (attributed here):** `PrerequisiteRegistry` interface;
  `WAITLIST_CANCELLED`; one-active-membership/re-enrollment-after-drop
  assumption; lookup-failure semantics (candidate stays queued, seat stays
  open, error surfaces — never treated as ineligibility); FIFO definition;
  policy wording; missing-rubric disclosure.
- **Edited:** the reference never executed its own JUnit suite (Maven
  unavailable in its runtime); this submission instead ships two runners and
  executes both.
- **Rejected:** copying the reference's code or text wholesale — all code here
  was written fresh in this session; the reference's scorecard-evidence table
  was replaced with plain documentation rather than reproduced.

**Files/decisions informed:** `EnrollmentService` (drop/promotion logic),
`EnrollmentOutcome`, `docs/design-spec.md`, `scripts/*`.

---

## Activity 4 — Implementation and test-case generation

**Prompt (OpenCode CLI / MiMo-V2.6-Flash):** "save this into a file & continue with project" — implement
`PLAN.md` v3 in full: production sources, both test suites, both runners, the
CLI demo, and the documentation set.

**AI response summary:** authored all files under `src/`, `scripts/`, and
`docs/`, then executed the suites iteratively. Three defects were found and
fixed during verification — each caught by running the code, not by trusting
the AI's first draft:

1. **`ExecutorService` try-with-resources is Java 19+.** Compilation with
   `--release 17` failed. *Edited:* replaced with explicit
   `shutdown()`/`awaitTermination()` in both concurrency tests.
2. **Wrong test scenarios (capacity assumption).** Queue-focused tests used a
   capacity-2 offering while assuming learners were queued; they had actually
   taken seats, so the tests were vacuous or failing. *Edited:* queue-scenario
   tests rewritten against a capacity-1 offering (and one assertion corrected
   where a "first drop" of an enrolled learner must be `DROPPED`, not
   `NOT_ENROLLED`).
3. **Boxing bug in the dependency-free runner's assertion helper.**
   `Integer(1).equals(Long(1))` is false, producing "expected <1> but was
   <1>". *Edited:* compare as `long` in the two affected checks.

**Disposition:** AI suggestions for the fixes were **edited** (defects 2 and 3
were AI-authored bugs corrected by AI review against the stated invariants);
no suggestion was accepted unverified — every fix was re-proven by re-running
the suites.

**Verification:** both suites executed green afterwards (evidence below).

---

## Activity 5 — Java 25 LTS migration

**Prompt (migration review produced in ChatGPT / GPT-6, forwarded by the
candidate):** the candidate forwarded a migration review instructing: JDK 25
LTS with `--release 25`, no preview features, `-Xlint:all -Werror`; move Java
resolution into a shared `scripts/common.sh` with a `JAVA_HOME` fallback for
Linux reviewers instead of duplicating it across scripts; replace
`ReentrantLock` with `synchronized` under a documented sole-owner condition;
switch concurrency tests to virtual threads while keeping `CountDownLatch` and
`Future.get(timeout)`; pin **JUnit 6.1.3** rather than staying on the JUnit 5
line; initialize a git repo; keep the deliverables and scope unchanged —
"Java 25 is the toolchain, not the feature being assessed."

**Disposition:**
- **Accepted:** `scripts/common.sh` (`JAVA_HOME` → macOS `java_home -v 25` →
  `PATH`); `synchronized` methods + sole-owner condition + no-mutable-getters
  condition (both added to design-spec §6); JUnit 6.1.3 — this **superseded**
  the earlier JUnit 5 instruction, and was accepted because the suite uses
  only conventional Jupiter APIs (`@Test`, `assertEquals`, `assertThrows`);
  virtual-thread executors with try-with-resources (valid again at release 25);
  `git init` + initial commit.
- **Corrected (review claim rejected as factually wrong):** the review
  asserted `CourseOffering` could expose mutable internal state. The record
  already applies `Set.copyOf` in its compact constructor and contains no
  queue (the `ArrayDeque` lives in the service). Verified by reading the
  code; no change made.
- **Kept per candidate decision:** the `PrerequisiteRegistry` design. The
  review's `updateLearner()` proposal was declined as redundant — the
  registry's mutation API already implements dynamic eligibility, and both
  tests the review called "missing" already existed and passed
  (`removesIneligibleHeadAndPromotesNextEligibleLearner`,
  `eligibilityUpdatePreservesOriginalQueuePosition`).
- **Rejected:** preview features, structured concurrency, inheritance, or any
  other Java 25 feature not required by the brief.

**Files/decisions informed:** `scripts/common.sh` (new), all three runner
scripts (`--release 25`, JUnit 6.1.3 pin), `EnrollmentService`
(`ReentrantLock` → `synchronized`), `ConcurrencyTest` and
`AcceptanceSelfTest` (virtual threads), `PLAN.md` (v5), `README.md`,
`docs/design-spec.md`, `docs/limitations.md`, this record.

**Verification:** all three scripts re-executed on Corretto 25.0.5.1 with
JUnit 6.1.3 — outputs below.

---

## Activity 6 — Test coverage increase

**Prompt (OpenCode CLI / MiMo-V2.6-Flash):** "increase test coverage."

**AI response summary:**
- Added `scripts/coverage.sh` (pinned JaCoCo 0.8.16 agent + CLI, SHA-256
  verified like the JUnit jar) and measured a **baseline first**: 59.1% line /
  60.3% branch — weakest classes `RegistrationCli` (0%), `EnrollmentResult`
  (44%), `InMemoryPrerequisiteRegistry` (65%).
- Added five test classes (`CourseOfferingTest`, `EnrollmentResultTest`,
  `EnrollmentSnapshotTest`, `InMemoryPrerequisiteRegistryTest`,
  `RegistrationCliTest`) and extended `EnrollmentServiceTest` (+9),
  `ConcurrencyTest` (+2: concurrent drops promoting every queued learner
  exactly once; snapshots never exceeding capacity under concurrent enrolls),
  and the acceptance runner (+4 checks: ID trimming/case sensitivity,
  multi-seat promotion chain, mid-queue cancellation, CLI demo smoke).

**Disposition:**
- **Accepted — one production change driven by a failing test:**
  `InMemoryPrerequisiteRegistry.meetsPrerequisites` returned `false` for an
  unknown learner even when the requirement set was empty. An offering with no
  prerequisites should accept anyone (vacuous truth). Fixed in production,
  documented in design-spec §3 assumption 4, and covered by
  `offeringWithoutPrerequisitesAcceptsUnrecordedLearners` and
  `emptyRequirementSetIsAlwaysMet`.
- **Edited (three AI-authored test bugs corrected during verification):**
  `L6` was used in a multi-seat test but never registered as eligible in the
  shared test registry; the enum-contract test compared `List<String>` to
  `List<EnrollmentOutcome>` (typed `equals` can never match — mapped to
  `Enum::name`); the CLI `status` test expected a seeded snapshot, but `status`
  intentionally runs on a fresh service (expectation corrected to the actual
  unseeded behavior rather than changing the CLI).
- **Rejected:** covering the CLI's `System.exit(2)` argument-error paths in
  process — doing so would terminate the test JVM or require deprecated
  `SecurityManager` machinery; the tradeoff is documented instead.

**Files/decisions informed:** `scripts/coverage.sh` (new),
`InMemoryPrerequisiteRegistry.java`, five new test classes, three extended
test classes, `docs/design-spec.md` §3, `README.md`, `.gitignore`
(`coverage/`).

**Verification:** 62/62 JUnit tests, 16/16 acceptance checks, demo unchanged,
coverage re-measured (evidence below).

---

## Activity 7 — Independent senior code review (fresh context)

**Setup:** to avoid the implementing conversation reviewing its own
decisions, the review was delegated to a **fresh-context subagent with no
memory of the implementation**, instructed to work read-only (no file
modifications, no commits). The prompt (**OpenCode CLI / MiMo-V2.6-Flash
fresh-context subagent**) was the full review brief: act as an
independent Senior/Staff Java Engineer; review areas A–G (business
correctness, state invariants, concurrency, domain/API design, automated
testing, Java 25 quality, build & reproducibility); output a P0–P3 findings
table with file/line, impact, smallest fix and confirmation status per
finding, plus an acceptance-criteria coverage matrix, missing test scenarios,
concurrency-risk and architecture assessments, and a PASS / PASS WITH ISSUES /
FAIL verdict; distinguish real defects from preferences; do not invent bugs.

**Findings (reviewer's IDs):** verdict **PASS WITH ISSUES, no P0** — core
state machine correct against all ten business rules.

| ID | Sev | Finding |
|---|---|---|
| F1 | P1 | `scripts/common.sh` `_java_major` sed captured the *last* version component (`javac 25.0.5.1` → `1`; `javac 1.8.0_411` → `411`, a false-accept of JDK 8). The Linux/`JAVA_HOME` path the script exists for was broken; masked on macOS because the `java_home` branch never calls it. Independently confirmed by the implementer earlier in the same session (empirical `sed` probes). |
| F2 | P2 | After a failed promotion lookup ("open seat + non-empty queue"), a new `enroll` jumped the queue while the queued head got `ALREADY_WAITLISTED` and starved. |
| F3 | P2 | `coverage.sh` neither downloaded nor checksummed the JUnit jar it executes (fresh clone failed; integrity gap vs `test.sh`). |
| F4 | P2 | Acceptance runner's javadoc/README claimed "every acceptance criterion" but lacked rule 7 (vacant seat), failure semantics, concurrent drops, snapshot immutability. |
| F5 | P2 | Concurrency tests were single-verb only: no mixed enroll+drop, no concurrent duplicate drop, no registry-mutation-during-promotion. |
| F6–F13 | P3 | Test compile lacked `-Werror`; `trim()` vs `isBlank()` inconsistency; `EnrollmentResult` canonical constructor bypassed factory invariants; `EnrollmentSnapshot` accepted negative capacity; PATH branch could pair `javac`/`java` from different JDKs; stale PLAN tree; incomplete coverage-remainder claim + dead `while` capacity term; "enroll only once" interpretation needs brief-level confirmation. |

The reviewer also empirically re-verified recorded evidence unprompted (all
3 pinned SHA-256 checksums, the 62/16 counts, and the coverage CSV totals
matching README's 94.6%/93.3%), and produced a 26-row acceptance-criteria
coverage matrix (24 covered, AC8/AC16/AC17/AC18/AC19/AC20/AC22/AC24 JUnit-only,
AC26 uncovered).

**Disposition:** see Activity 9 (triage).

---

## Activity 8 — Adversarial test-scenario review (fresh context)

**Setup (prompt to an OpenCode CLI / MiMo-V2.6-Flash fresh-context
subagent):** a second fresh-context, read-only subagent asked to think as an
adversarial QA engineer — not code quality, but *"how could this break, and
what test would expose it"* across eleven scenarios (eligibility change before
promotion, repeated drops, capacity races, duplicate requests, cancellation
targeting, one-seat/one-promotion, empty queue, snapshot mutation, exception
paths and recovery, ID handling, plus anything the existing suite misses).
Each answer had to state reachability, existing coverage (naming the test),
a concrete given/when/then with exact assertions, and an explicit *"no defect
is possible here, because…"* where true — so the reviewer could not pad with
invented bugs.

**Findings (reviewer's IDs):**

- **D1** (= senior F2): the failure-recovery state lets a newcomer bypass the
  queue while the head starves; *zero tests issue any request after a failed
  promotion* — the entire recovery path was untested. Rated as their top
  (P0-test) gap; both reviewers independently proposed the same regression
  test as highest value.
- **D2** (independently converging with the implementer's own earlier P2):
  `recordCompletions("L1", Set.of("A"," "))` persisted `"A"` then threw —
  exception with partial mutation; their test fails against the then-current
  code.
- **D3** (exotic): a registry reentering the service during the promotion
  lookup could push enrolled to `capacity + 1` (capacity checked before the
  external call, not re-validated after).
- **D4** (borderline): `trim()` vs `strip()` — NBSP/ideographic-space IDs as
  split-brain identities.
- **Blind spots:** no mixed-outcome concurrency, no eligibility mutation during
  races, no request-after-failure; plus smaller gaps (consecutive ineligible
  heads, `CourseOffering` blank/null prerequisite entries, `coverage.sh`
  JUnit checksum, CLI `drop <unknown>`).
- **Explicitly cleared** (defect could not be constructed): enroll/enroll
  capacity races, duplicate suppression, cancel targeting, one-seat/one-
  promotion atomicity, snapshot immutability/linearizability, ID normalization
  under the monitor — "the single intrinsic monitor covers every
  check-and-act pair with no intervening monitor-releasing call."

**Disposition:** see Activity 9 (triage).

---

## Activity 9 — Triage and fix cycle

**Prompt (OpenCode CLI / MiMo-V2.6-Flash, condensed):** the candidate's
triage of the unified findings table — fix **everything** in the table; fix
the F2 queue-jump by **promote-first in `enroll`**; keep the
one-*active*-membership reading of "enroll only once" and defend it (F13: no
code change).

**AI response summary / disposition:** every finding below was **accepted and
applied** as the smallest change plus a regression test each; F13 was **kept
without a code change** — a deliberate, documented interpretation, not an
oversight.

**Fixes applied (smallest change + regression test each):**

| Finding | Fix |
|---|---|
| F1 (P1) | `_java_major` → `sed -E 's/^[^0-9]*([0-9]+).*/\1/'` plus `_assert_java_major_parser()` smoke test run by every script (pins `25.0.5.1`→25, `17.0.9`→17, `1.8.0_411`→1, `25`→25) so the parser cannot regress silently. |
| F2/D1 | `enroll` self-heals: when the queue is non-empty and a seat is open (only reachable after a failed lookup), eligible heads are drained *before* the caller is evaluated; duplicate check still precedes it; eligibility check still precedes it (so ineligible requests mutate nothing). Documented in design-spec §5 with the recovery rule. |
| D2 | `recordCompletions` validates every element in a first loop, then mutates. |
| F3 | `ensure_junit_jar()` + `sha256_of()` extracted into `common.sh`; both `test.sh` and `coverage.sh` call it (no more hardcoded literals). |
| F4 | Five new acceptance checks: vacant-seat-when-none-eligible, registry-failure-during-promotion (incl. post-failure recovery), concurrent drops promote exactly once, snapshot immutability, offering-without-prerequisites; plus the missing blank-`drop` assertion. The "covers every acceptance criterion" claim now holds. |
| F5 | Four new concurrency tests: mixed enrolls+drops (safety invariants), concurrent duplicate drop → exactly one state change, concurrent duplicate cancellation → exactly one removal, eligibility mutation racing a promotion walk; plus mixed-whitespace duplicate enrolls. |
| F6 | `-Werror` added to test compilation in `test.sh` and `coverage.sh`. |
| F7/D4 | `normalize` uses `strip()`; Unicode-whitespace IDs rejected; NBSP-prefixed ID pinned as a distinct identity (characterization). |
| F8/F9 | Compact constructors: `EnrollmentResult` (outcome non-null; learner ID present **iff** `DROPPED_AND_PROMOTED`), `EnrollmentSnapshot` (non-blank ID, non-negative capacity). |
| F10 | `JAVA` derived from the chosen `JAVAC` in all three resolution branches (paired toolchain). |
| F11 | PLAN layout tree updated (8 test classes, `coverage.sh`, shared `common.sh` responsibilities). |
| F12 | Coverage-remainder claim reworded accurately; the `while` capacity term kept as documented defense-in-depth (comment added) rather than deleted. |
| D3 | Capacity re-check after the external lookup + queue-head re-validation. **Candid note:** the first hardening attempt was wrong — restoring a stale `head` after a reentrant inner promotion created dual membership; the newly written `reenteringRegistryCannotPushEnrolledPastCapacity` test **caught this defect in the fix itself** on its first run, and the head-guard was added. |
| mine | `removeCompletion` validates `prerequisiteId` (IAE, was NPE); empty-requirement contract + no-reentrancy expectation documented on `PrerequisiteRegistry`. |
| D4-extra | `CourseOffering` rejects blank/null prerequisite entries (IAE, was accept-blank / raw NPE). |
| Senior extras | Subprocess CLI exit-code tests (`ProcessBuilder`, exit 2 + usage) — this **reverses** Activity 6's rejected in-process approach: the reviewer's subprocess idea avoids both `System.exit` hazards and deprecated `SecurityManager`; multiple-consecutive-ineligible-heads test; duplicate-before-eligibility ordering tests (incl. proof via failing registry); drop/cancel of learners whose eligibility lapsed; `NOT_ENROLLED` after ineligible removal; `recordCompletions(null)` (the previously uncovered line). |

**Rejected/deferred:** none beyond F13 (interpretation kept as documented —
a deliberate decision, not an oversight).

**Verification (all executed on Corretto 25.0.5.1):** see the current
evidence below — including the pre-fix probe compiling the eight key
regression tests against the pre-fix sources from commit `1762e9a`:
**8/8 failed there; 87/87 pass against the fixed code.** The empty-tree
`git status`/`git diff --check` and a manual diff review were also run before
committing; a green suite was not treated as proof by itself (the D3 episode
is the concrete example of a test catching a defect in reviewed code).

---

## Activity 10 — External independent code review (F-01…F-08) and fix cycle

**Setup (review produced in ChatGPT / GPT-6):** an independent reviewer —
working read-only outside this session, against the submitted archive
(source, tests, scripts, docs, git state) —
produced a PASS WITH ISSUES verdict with eight findings plus a packaging
observation. Unlike Activities 7–8, this review was *not* run as a subagent
of this session: it examined the artifact as delivered, including re-running
the suites itself (on **JDK 21** with `--release 21`, since its environment
lacked JDK 25: 87/87, 21/21, coverage 94.9%/96.3% matching the recorded
numbers, all pinned checksums matched — an honest corroboration, explicitly
not a substitute for our JDK-25 script runs). Both P1s were then confirmed
by the implementer against the committed code (`3d05aab`) before any fix.

**Candid note:** F-01 was a real defect in the Activity-9 recovery fix — the
code and its comment said "drain eligible heads" (plural) while the helper
returned after the *first* promotion, and the design-spec overstated the same
behavior. The external review caught a claim that did not match the code.

**Prompt (OpenCode CLI / MiMo-V2.6-Flash):** apply the candidate's triage —
fix **all** findings F-01…F-08; F-01 result reporting = **first-promoted +
documented** (no list-valued API); **no packaging script** (clean submission
zip to be built manually at submission time from tracked files only).

**AI response summary:** all eight findings fixed, each with a regression test
(table below); the packaging item was recorded as a user decision and no
script was added.

**Findings and dispositions (all fixed):**

| ID | Sev | Disposition |
|---|---|---|
| F-01 | P1 | **Fixed.** `promoteFromWaitlist` now drains in a loop — promoting eligible heads in FIFO order while seats remain, stopping on full/empty/lookup-throw — used by both `drop` and the `enroll` self-heal. `EnrollmentResult.promotedLearnerId` reports the **first** promoted learner (user decision), documented in the record's javadoc and design-spec §4/§5/§7; the snapshot shows the full effect. Two deterministic regression tests: two accumulated vacancies drained before a newcomer; a later drop draining an existing backlog. Overstated comments corrected. |
| F-02 | P1 | **Fixed.** The registry stores one **immutable snapshot** per learner: all writes (single, bulk, remove) go through `ConcurrentMap.compute` building `Set.copyOf` (bulk validates first, then one compute — preserving the D2 no-partial-write rule); `meetsPrerequisites` performs **one `get()`** and evaluates `containsAll` against that snapshot. Stress test = the reviewer's exact repro: a writer flips `{A}` ↔ `{B}` (remove-then-add, never both stored) while four readers evaluate `{A,B}` — eligibility must never be observed true. Design-spec §2/§3 and limitations #3 document "current = latest committed per-learner snapshot; **not** a distributed transaction". |
| F-03 | P2 | **Fixed.** `ConcurrencyTest` javadoc and the racing-eligibility test now state explicitly that they prove *membership safety*, not eligibility-decision consistency, and cross-reference the new torn-snapshot test as the proof of the latter. |
| F-04 | P3 | **Fixed.** `demo` and `status` now validate exact arity through a shared `requireExactArity` (usage → stderr, exit 2), same as `enroll`/`drop`; three new subprocess tests (surplus `demo`, `status`, `enroll`). |
| F-05 | P3 | **Fixed.** The subprocess helper redirects output to a temp file, calls `waitFor(30s)` **before** any read, destroys the child on timeout (partial output preserved for diagnostics), then reads. Both old subprocess tests refactored onto it. |
| F-06 | P3 | **Fixed.** `EnrollmentSnapshot`'s compact constructor validates cross-field invariants: enrolled ≤ capacity, no duplicate IDs in either list, no learner in both lists. Four tests incl. the accepted boundary (enrolled == capacity). |
| F-07 | P3 | **Fixed.** Design-spec §8 rewritten: O(1) expected set membership, O(W) deque traversal/cancellation, O(k) promotion walk with k ≤ W — no more self-contradiction. |
| F-08 | P3 | **Fixed.** The registry strips learner IDs at every entry point (same rule as the service), the interface javadoc states the canonical-ID contract for implementors, and two tests pin padded-ID parity (record/find/remove through padded forms; Unicode-blank rejection). |
| Packaging | — | Not a repository defect (`.gitignore` already excludes jars, coverage, `.DS_Store`). Per user decision no script was added; the clean archive is built manually at submission from `git ls-files` (tracked files only). |

**Verification (executed on Corretto 25.0.5.1):** pre-fix probe — the nine
key new regression tests compiled against the pre-fix sources at `3d05aab`:
**9/9 failed there** (F-01: newcomer enrolled instead of waitlisted and
`[L3]` instead of `[L3,L4]`; F-04: `demo extra` ran instead of exiting 2;
F-06: no IAE thrown; F-08: padded record not found; F-02: **530 torn
eligibility observations** — the probabilistic stress test caught the defect
decisively on this run). Final: 101/101 JUnit, 21/21 acceptance, demo
unchanged, 95.5% line / 96.8% branch, `git diff --check` clean, manual diff
review of the production changes performed before committing.

---

## Activity 11 — Second external deep code review (F-01…F-05) and fix cycle

**Setup (review produced in ChatGPT / GPT-6):** a second independent
read-only review of the delivered archive (18 Dec 2026), broader in scope
than the first: production code, tests,
concurrency, complexity, memory, SOLID, duplication/dead code, CLI, scripts,
docs, dependency checks, reproducibility. Verdict **PASS WITH ISSUES** — it
explicitly confirmed that the two P1s from the previous review were fixed,
and returned two P2s plus smaller items. Its execution environment had
**JDK 21 only**: it ran 101/101, 21/21, 95.54%/96.80% with `--release 21`,
matched all pinned checksums, `bash -n`, `jdeps` (java.base only), and a
20-run concurrency batch — corroboration of the recorded numbers, not a
replacement for our JDK-25 script runs (which it explicitly said so itself).

**Prompt (OpenCode CLI / MiMo-V2.6-Flash):** apply the candidate's triage —
fix **all seven** required items (F-01…F-05 plus `--fail-if-no-tests` and
README/limitations wording); optional cleanups = **safe subset only** (atomic
JAR download + `offeringId` trim→strip); keep
`EnrollmentSnapshot.toString()` as the pinned CLI output contract; skip the
shared-normalization utility and the empty-registry-entry cleanup (both on
the reviewer's own advice).

**AI response summary / disposition:** the seven required items **fixed**, the
safe subset **applied**, two optional cleanups **skipped** on the reviewer's
own advice, the `toString()` override **kept deliberately** (full dispositions
in the table below).

**Candid notes:** (a) the F-05 test *pins* existing behavior rather than
detecting a defect — the probe below shows it passing against pre-fix code,
by design; (b) the reviewer reported one unattributed transient 10-second
stall in an early concurrency batch (a later 20/20 batch passed) — F-02's
timeout hardening addresses the class of issue but does not prove the cause
of that stall; (c) I found one normalization gap the reviewer did not flag:
`offeringId` still used `trim()` while the rest of the project standardized
on `strip()` (F7/D4 from Activity 9) — fixed in the same edit as F-01.

**Findings and dispositions:**

| ID | Sev | Disposition |
|---|---|---|
| F-01 | P2 | **Fixed.** `CourseOffering` now `strip()`s every required-prerequisite entry (rejecting blank-after-strip), collapsing whitespace variants into one requirement, and stores the normalized set — parity with the registry's storage rule, so a padded requirement matches a canonical completion. Plus `offeringId` `trim()`→`strip()` (my addition). Tests: unit strip, duplicate-collapse, and the service-level repro (`' ALG101 '` requirement + `'ALG101'` completion → `ENROLLED`). Read path in the registry stays allocation-free: normalization lives at construction boundaries only. |
| F-02 | P2 | **Fixed.** `runConcurrently` no longer relies on `ExecutorService.close()` inside try-with-resources (which awaits termination indefinitely and could defeat the timeout): one **shared deadline** bounds the whole run (each future gets only the remaining budget), and any failure triggers `shutdownNow()` + a bounded 10-second `awaitTermination` before the **original** exception is rethrown, with the timed-out task's index named in the message and lingering tasks reported via `addSuppressed`. |
| F-03 | P3 | **Fixed.** `EnrollmentSnapshot` now requires `capacity > 0` (matching `CourseOffering`) and rejects blank learner IDs in either list; the javadoc enumerates the specific invariants instead of over-claiming (lesson from the previous cycle's overstated comment). Two boundary tests. |
| F-04 | P3 | **Fixed (wording).** Design-spec §5 recovery paragraph and limitations #4 now say the drain runs on "the next **valid, non-duplicate enrollment request that passes prerequisite validation** … before deciding whether the caller receives a seat or joins the tail" — matching the real check order (dup → caller eligibility → self-heal → seat), and noting rejected requests never reach the self-heal because they mutate nothing. No behavior change. |
| F-05 | P3 | **Fixed (contract).** Design-spec §5 gains an explicit "the walk is not transactional" paragraph: promotions/removals completed before a throwing lookup stay applied; only the failing candidate stays queued. New test with a fail-on-specific-learner registry drives exactly that interleaving (two vacancies → first promotion succeeds → second lookup throws → committed progress asserted). |
| #6 | — | **Fixed.** `coverage.sh` passes `--fail-if-no-tests`, parity with `test.sh`. |
| #7 | — | **Fixed.** README acceptance-runner wording → "core acceptance behaviors"; limitations #4 folded into F-04. |
| Atomic download | opt | **Fixed (safe subset).** New `download_atomic()` in `common.sh` (temp file + move) used by both `ensure_junit_jar` and `coverage.sh`'s `fetch` — a failed download can no longer poison `lib/` until manual deletion. |
| #8 toString | opt | **Kept deliberately.** The default record `toString()` is shape-identical, but the override explicitly pins the CLI output format that tests and users see; removal would be churn without benefit. |
| #9 shared util | opt | **Skipped** — reviewer advised against over-abstraction; two helpers with parity tests remain. |
| #10 empty entries | opt | **Skipped** — minor retention in a bounded slice; empty-set ≡ absent for eligibility. |
| null→empty prereq set | — | **Keep, defend** — documented and tested fail-open assumption, same class as the one-active-membership reading. |

**Verification (executed on Corretto 25.0.5.1):** pre-fix probe against
HEAD `f0898e8` — the five defect-detecting tests **all failed there** (raw
`[ ALG101 ]` stored; 3 requirements instead of 1; `PREREQUISITE_NOT_MET`
instead of `ENROLLED`; no IAE for capacity 0; no IAE for blank IDs) and the
F-05 contract test **passed there by design** (it pins current behavior —
reported honestly rather than counted as a detection). Final: 107/107
JUnit, 21/21 acceptance, demo unchanged, 95.8% line / 97.0% branch,
`bash -n` clean on all scripts, `git diff --check` clean, manual diff review
of the production changes performed before committing.

---

## Activity 12 — Demo-coverage enhancement (all ten outcomes in the CLI demo)

**Type:** a demonstration-coverage enhancement, **not a production defect
correction**. All six behaviors added to the demo already had unit and
acceptance coverage — they were *undemonstrated in the manual CLI
demonstration*, not missing from the implementation. No production logic
changed in this activity (`EnrollmentService`, `EnrollmentSnapshot`, and the
registry are untouched; only `RegistrationCli.runDemo` and its helpers).

**Trigger (proposal drafted in OpenCode CLI / MiMo-V2.6-Flash; review
feedback from ChatGPT / GPT-6, relayed by the candidate):** the user reviewed
a proposed demo extension against the actual `RegistrationCli`,
`EnrollmentService`, registry, and tests, and approved it **with four
adjustments**, all of which were adopted:

1. **Removed an unnecessary operation** the proposal contained: revoking
   EVA's prerequisite after she had already cancelled her queue entry would
   mutate nothing observable — noise pretending to be a scenario.
2. **Fixed the exact 14-step execution order** (fill → duplicate → promote →
   repeated drop → duplicate queue join → mid-queue cancel → ineligible
   request → eligibility lapse → promote-next → vacant seat → ineligible
   again → blank ID → re-enrolment).
3. **Required two explicit prints**: `availableSeats -> 1` (because
   `EnrollmentSnapshot.toString()` does not include `availableSeats()`) and
   an intermediate state line after the mid-queue cancellation showing
   `waitlistedLearners=[DAN, FRANK]` — making the output self-explanatory.
4. **Required scenario-specific assertions** (exact strings such as
   `enroll DAN   -> ALREADY_WAITLISTED`), not bare-word checks like "the word
   `WAITLISTED` appears somewhere".

Wording correction also adopted: these are **six previously *undemonstrated*
CLI scenarios**, not "missing" ones.

**What the demo now shows (all 10 outcomes):** `ENROLLED`, `WAITLISTED`,
`ALREADY_ENROLLED`, `ALREADY_WAITLISTED`, `PREREQUISITE_NOT_MET`, `DROPPED`,
`DROPPED_AND_PROMOTED` (twice — plain FIFO, then ineligible-head-skipped),
`WAITLIST_CANCELLED`, `NOT_ENROLLED`, `INVALID_REQUEST`, plus the policies:
eligibility checked before capacity (ineligible learner never queued),
eligibility revalidated at promotion (ineligible head removed permanently →
next eligible promoted in FIFO order — the design-spec §3 worked example),
seat stays vacant when nobody eligible remains, blank-ID rejection without
mutation, and re-enrolment after a successful drop taking the vacant seat.

**Deliberately excluded from the demo** (documented, all covered by tests):
concurrency (nondeterministic output has no place in a scripted
demonstration), registry-failure/self-heal/partial-walk (requires injected
exceptions; presented verbally and backed by tests), and the vacuous-truth
empty-requirement offering (would need a second offering instance).

**Verification (executed on Corretto 25.0.5.1, measured — not assumed):**
`./scripts/demo.sh` output compared line by line against the user's approved
14-step table (every intermediate state matched: queue `[DAN, FRANK]` after
the mid-queue cancel, `[CARA, FRANK]` after the ineligible-head promotion,
`availableSeats -> 1` after the vacancy, final `enrolledLearners=[FRANK,
CARA]`); **107/107 JUnit** (the seven original demo assertions kept, ten
added; final-state pin updated), **21/21 acceptance** (seven scenario checks
added to `cliDemoSmoke`), coverage **measured at 95.8% → 96.1% line / 97.0%
branch** (the new in-process demo lines are instrumented; `RegistrationCli`
85.5% → 89.0% — the 8 still-missed lines remain the subprocess-only
`System.exit(2)`/arity paths), `bash -n` clean, `git diff --check` clean,
manual diff review performed.

**No pre-fix probe applies to this activity** — there was no defect to detect;
a probe would be theater. Activities 10 and 11's "demo unchanged" statements
remain historically true for those cycles.

---

## Activity 13 — Generic-capacity boundary test and clarification (external feedback)

**Type:** test + documentation addition in response to external feedback on
the demo's use of capacity 2. **No production code changed** (`src/main`
untouched).

**Trigger (feedback from ChatGPT / GPT-6 external review; implemented in
OpenCode CLI / MiMo-V2.6-Flash):** external review noted the demo uses a
capacity-2 offering and recommended pinning that the implementation is not
accidentally dependent on that size — "the business rule is generic capacity management, not a
two-seat registration system" — via a capacity-boundary test (e.g. capacity
1 and 5) plus a clarifying statement.

**Verification before acting (honest finding: the recommendation was
partially pre-satisfied):** the existing suite already exercised capacity
**1** (8 JUnit + 6 acceptance usages), **2** (demo + default fixture),
**3** (`multipleDropsPromoteInFifoOrderAcrossSeats`, acceptance
`multiSeatPromotionChain`), **5** (acceptance concurrency, 50 learners /
cap 5), and **0 / negative** (`zeroCapacityIsRejected`,
`offeringRejectsNonPositiveCapacityAndBlankId`). No doc assumed capacity 2 —
design-spec §4 states the generic invariant `0 <= enrolledCount <= capacity`.
Reported to the reviewer rather than pretending the gap was larger than it
was.

**What was added anyway (reviewer-approved refinement):**

1. **One JUnit test**, `capacityIsGenericBeyondTheDemoSizeWithFifoPromotion`
   (`EnrollmentServiceTest`), reusing the existing `serviceWithCapacity`
   helper with **capacity 30** and **32 programmatically generated learners**
   (`String.format("L%02d")`, zero-padded to avoid clashing with L1..L5):
   first 30 enrolled, 31st/32rd queued, snapshots verified **before and
   after** promotion (seat refilled, never exceeded, queue in exact FIFO
   arrival order, promoted learner joins the enrolled tail), then a second
   drop drains the last queued learner. Explicit framing comment: capacity
   boundary test, **not** a performance benchmark.
   - An initial version of the test failed on an **assertion bug in the
     test itself** (expected the promoted ID to equal the dropped learner;
     the service correctly promoted the earliest queued learner, L31). The
     test assertion was corrected — the production code was right; recorded
     because it is exactly the kind of AI/author slip this record exists to
     be candid about.
2. **Doc clarifications** (README demo paragraph, design-spec §1): capacity
   is an **immutable offering attribute set at construction — not a
   configurable policy**; the demo's capacity 2 is a deliberate walkthrough
   choice; the suite covers 1, 2, 3, 5, 30; eligibility and FIFO remain
   fixed policies (§9). Wording deliberately avoids calling capacity
   "configurable," per the brief's "no configurable policy engine" —
   **no configurability was added**; §9's non-goals stand unchanged.

**Verification (executed on Corretto 25.0.5.1, measured):** 108/108 JUnit
(count claimed only after the suite executed; 107 → 108), 21/21 acceptance,
demo output unchanged, coverage **measured 96.1% line / 97.0% branch**
(test-only change — production untouched, so coverage holds), `bash -n`
clean, `git diff --check` clean, manual diff review performed. No pre-fix
probe applies — no defect in the implementation was being fixed.

---

## Activity 14 — Demo tail: whitespace normalization and re-enrolment into the waitlist

**Type:** demonstration-coverage enhancement, **not a defect correction** —
same framing as Activity 12. Both added behaviors were already unit-tested
(`normalize()` at `EnrollmentService`; one-active-membership re-enrolment);
they were *undemonstrated in the manual CLI demo*. The production change is
two appended `println` statements in `RegistrationCli.runDemo`.

**Prompt (OpenCode CLI / MiMo-V2.6-Flash, condensed):** asked what else the
demo could cover after Activity 12. **AI response summary:** an inventory of
candidates was taken against the actual code and triaged — two added, five
rejected (dispositions in the table):

| Candidate | Disposition |
|---|---|
| Whitespace-normalized duplicate ID | **added** — one line, real policy, previously invisible |
| Re-enrolment into the waitlist when full | **added** — two lines, completes the re-enrolment story (seat *and* queue) |
| Snapshot immutability (mutating a copied list) | rejected — try/catch print is clunky in a linear walkthrough; covered by tests |
| Vacuous-truth (no-prerequisite) offering | rejected — would overturn the exclusion documented in Activity 12 (needs a second offering) |
| Consecutive ineligible heads | rejected — would alter the externally approved 14-step narrative |
| Registry failure / self-heal / partial walk | rejected (again) — would require failure-injection hooks in the production CLI; `jshell-scenarios.md` covers it |
| Concurrency | rejected (again) — nondeterministic output |

**What the demo now shows:** the approved 14 steps run **unchanged and in
order**; two lines append after step 14:

1. `enroll "  CARA  " -> ALREADY_ENROLLED` — contrasted with step 13's
   blank ID → `INVALID_REQUEST`: blank is rejected, padded normalizes to the
   same learner.
2. `enroll ASHA  -> WAITLISTED` — ASHA dropped in step 4; after CARA's
   re-enrolment the offering is full again, so a dropped learner re-joining
   **queues like anyone else**. Final state:
   `enrolledLearners=[FRANK, CARA], waitlistedLearners=[ASHA]`.

Wording discipline maintained: *previously undemonstrated, not missing*.

**Verification (executed on Corretto 25.0.5.1, measured):** demo output
eyeballed (18 outcome-bearing lines; final state `[FRANK, CARA]` /
`[ASHA]`); **108/108 JUnit** (assertions added to existing tests — count
unchanged from Activity 13; final-state pin updated to `[ASHA]`,
`waitlistedLearners=[]` re-labelled because it now occurs mid-flow after the
skip-and-remove promotion), **21/21 acceptance** (4 scenario-specific checks
added to `cliDemoSmoke`), coverage **measured 96.1% line / 97.0% branch**
(the change is in-process demo lines plus tests), `bash -n` clean,
`git diff --check` clean, manual diff review performed. No pre-fix probe
applies — no defect was being fixed.

---

## Activity 15 — Demo: vacancy when nobody in the queue is eligible (second promotion outcome)

**Type:** demonstration-coverage enhancement, **not a defect correction** —
same framing as Activities 12 and 14. The behavior was already unit-tested
(skip-and-remove with no eligible candidate); it was *undemonstrated in the
manual CLI demo*. The production change is appended output in
`RegistrationCli.runDemo`.

**Trigger (recommendation from ChatGPT / GPT-6 external review; implemented
in OpenCode CLI / MiMo-V2.6-Flash):** external review against the
Activity-14 state recommended **exactly one** further addition — "add only the vacant-seat scenario… your
demo will then illustrate both possible promotion outcomes" — and explicitly
resisted further expansion (all other candidates → tests/JShell only). The
distinction the reviewer drew was verified against `promoteFromWaitlist()`
before acting:

- **Step 11 (existing):** `drop CARA -> DROPPED` with an **empty** queue —
  the `waitlist.isEmpty()` short-circuit.
- **New step 18:** a **non-empty** queue walked end-to-end — ASHA's
  completion revoked while she waits, `drop FRANK` evaluates her, finds her
  ineligible, removes her **permanently**, reaches the end of the queue, and
  returns `DROPPED` with the seat unused.

Different branch of the same method; the pair (empty-queue vacancy vs
walked-and-emptied vacancy) completes the promotion-outcome story.

**What the demo now shows (appended after step 16, approved steps 1–16
unchanged):**

```
registry     -> ASHA's ALG101 completion revoked while queued
drop FRANK   -> DROPPED   (ineligible head removed, nobody eligible)
availableSeats -> 1
final state  -> ... enrolledLearners=[CARA], waitlistedLearners=[]
```

Demonstrates the reviewer's three points: ineligible queued learners are
removed permanently; a learner is not promoted merely because a seat opened;
capacity is correctly left unused when nobody eligible remains. Final state
changed from `[FRANK, CARA]`/`[ASHA]` to **`[CARA]`/`[]`**.

**Also rejected this cycle** (reviewer's table, agreement recorded): repeated
waitlist cancellation, revoke-then-restore, multiple consecutive ineligible
heads, capacity-30, simultaneous drops, snapshot mutation, empty-prerequisite
offering — all already covered by tests or JShell; none added.

**Verification (executed on Corretto 25.0.5.1, measured):** demo output
eyeballed (19 outcome-bearing lines; final state `[CARA]`/`[]`,
`availableSeats -> 1`), **108/108 JUnit** (assertions added to existing
tests — count unchanged; Activity-14 final-state pin updated, duplicate
`availableSeats` check in `cliDemoSmoke` removed as already present),
**21/21 acceptance**, coverage **measured 96.1% → 96.2% line / 97.0%
branch** (new in-process demo lines are instrumented), `bash -n` clean,
`git diff --check` clean, manual diff review performed. No pre-fix probe
applies — no defect was being fixed.

---

## Verification evidence

### Current: after Activity 15 (vacancy when nobody in the queue is eligible)

Executed with Corretto 25.0.5.1 LTS; all runs green:

| Command | Result |
|---|---|
| `./scripts/test.sh` | **108/108 JUnit tests** (count unchanged; Activity-14 final-state pin updated to `[CARA]`/`[]`, +3 assertions), checksum OK (6.1.3), `-Xlint:all -Werror` clean on main *and* test sources |
| `./scripts/acceptance.sh` | **21/21 acceptance checks** (final-state pin updated, +2 scenario checks in `cliDemoSmoke`) |
| `./scripts/demo.sh` | approved 16 steps unchanged + 2 appended (revocation → walked-queue vacancy) — **19 outcome-bearing lines**, final state `[CARA]` / `[]`, `availableSeats -> 1` |
| `./scripts/coverage.sh` | JaCoCo 0.8.16, checksum OK, `--fail-if-no-tests` — **measured 96.2% line / 97.0% branch** |
| `bash -n scripts/*.sh` | clean |
| pre-fix probe | **not applicable** — Activity 15 is a demonstration enhancement, not a defect fix |

Coverage progression (JaCoCo, line / branch):

| Stage | Line | Branch |
|---|---|---|
| Baseline (before coverage work) | 59.1% | 60.3% |
| After Activity 6 (coverage increase) | 94.6% | 93.3% |
| After Activity 9 (review fixes) | 94.9% | 96.3% |
| After Activity 10 (first external-review fixes) | 95.5% | 96.8% |
| After Activity 11 (second external-review fixes) | 95.8% | 97.0% |
| After Activity 12 (demo-coverage enhancement) | 96.1% | 97.0% |
| After Activity 13 (generic-capacity boundary test) | 96.1% | 97.0% |
| After Activity 14 (demo tail) | 96.1% | 97.0% |
| **After Activity 15 (walked-queue vacancy)** | **96.2%** | **97.0%** |

Per-class after Activity 15: registry 100%, `CourseOffering` 100%,
`EnrollmentResult` 100%, `EnrollmentSnapshot` 100%, `EnrollmentOutcome` 100%,
CLI command enum 100%, `EnrollmentService` 96.7% line (the 2 missed lines
remain the documented defense-in-depth capacity-restore guard),
`RegistrationCli` 89.0% line (the 8 missed lines remain the
`System.exit(2)`/exact-arity paths exercised only by uninstrumented
subprocesses; the demo lines are all covered in-process).

### After Activity 14 (demo tail: normalization + re-enrolment-into-queue)

Executed with Corretto 25.0.5.1 LTS; all runs green:

| Command | Result |
|---|---|
| `./scripts/test.sh` | **108/108 JUnit tests** (count unchanged from Activity 13; demo final-state pin updated + 2 assertions added, `cliDemoSmoke` +4), checksum OK (6.1.3), `-Xlint:all -Werror` clean on main *and* test sources |
| `./scripts/acceptance.sh` | **21/21 acceptance checks** (4 scenario-specific checks added to `cliDemoSmoke`) |
| `./scripts/demo.sh` | 14 approved steps unchanged + 2 appended (normalized duplicate, re-enrolment-into-queue) — **18 outcome-bearing lines**, final state `[FRANK, CARA]` / `[ASHA]` |
| `./scripts/coverage.sh` | JaCoCo 0.8.16, checksum OK, `--fail-if-no-tests` — **measured 96.1% line / 97.0% branch** |
| `bash -n scripts/*.sh` | clean |
| pre-fix probe | **not applicable** — Activity 14 is a demonstration enhancement, not a defect fix |

Coverage progression (JaCoCo, line / branch):

| Stage | Line | Branch |
|---|---|---|
| Baseline (before coverage work) | 59.1% | 60.3% |
| After Activity 6 (coverage increase) | 94.6% | 93.3% |
| After Activity 9 (review fixes) | 94.9% | 96.3% |
| After Activity 10 (first external-review fixes) | 95.5% | 96.8% |
| After Activity 11 (second external-review fixes) | 95.8% | 97.0% |
| After Activity 12 (demo-coverage enhancement) | 96.1% | 97.0% |
| After Activity 13 (generic-capacity boundary test) | 96.1% | 97.0% |
| **After Activity 14 (demo tail)** | **96.1%** | **97.0%** |

Per-class after Activity 14: registry 100%, `CourseOffering` 100%,
`EnrollmentResult` 100%, `EnrollmentSnapshot` 100%, `EnrollmentOutcome` 100%,
CLI command enum 100%, `EnrollmentService` 96.7% line (the 2 missed lines
remain the documented defense-in-depth capacity-restore guard),
`RegistrationCli` 89.0% line (the 8 missed lines remain the
`System.exit(2)`/exact-arity paths exercised only by uninstrumented
subprocesses; the demo lines are all covered in-process).

### After Activity 13 (generic-capacity boundary test)

Executed with Corretto 25.0.5.1 LTS; all runs green:

| Command | Result |
|---|---|
| `./scripts/test.sh` | **108/108 JUnit tests** (was 107; +1 generic-capacity boundary test at capacity 30), checksum OK (6.1.3), `-Xlint:all -Werror` clean on main *and* test sources |
| `./scripts/acceptance.sh` | **21/21 acceptance checks** (unchanged) |
| `./scripts/demo.sh` | unchanged — 14-step scenario, all 10 outcomes |
| `./scripts/coverage.sh` | JaCoCo 0.8.16, checksum OK, `--fail-if-no-tests` — **measured 96.1% line / 97.0% branch** (test-only change; production untouched, so coverage holds) |
| `bash -n scripts/*.sh` | clean |
| pre-fix probe | **not applicable** — Activity 13 adds a test and doc clarification, not a defect fix |

Coverage progression (JaCoCo, line / branch):

| Stage | Line | Branch |
|---|---|---|
| Baseline (before coverage work) | 59.1% | 60.3% |
| After Activity 6 (coverage increase) | 94.6% | 93.3% |
| After Activity 9 (review fixes) | 94.9% | 96.3% |
| After Activity 10 (first external-review fixes) | 95.5% | 96.8% |
| After Activity 11 (second external-review fixes) | 95.8% | 97.0% |
| After Activity 12 (demo-coverage enhancement) | 96.1% | 97.0% |
| **After Activity 13 (generic-capacity boundary test)** | **96.1%** | **97.0%** |

Per-class after Activity 13: registry 100%, `CourseOffering` 100%,
`EnrollmentResult` 100%, `EnrollmentSnapshot` 100%, `EnrollmentOutcome` 100%,
CLI command enum 100%, `EnrollmentService` 96.7% line (the 2 missed lines
remain the documented defense-in-depth capacity-restore guard),
`RegistrationCli` 89.0% line (the 8 missed lines remain the
`System.exit(2)`/exact-arity paths exercised only by uninstrumented
subprocesses; the demo lines are all covered in-process).

### After Activity 12 (demo-coverage enhancement)

Executed with Corretto 25.0.5.1 LTS; all runs green:

| Command | Result |
|---|---|
| `./scripts/test.sh` | **107/107 JUnit tests** (count unchanged; 10 demo assertions added, final-state pin updated), checksum OK (6.1.3), `-Xlint:all -Werror` clean on main *and* test sources |
| `./scripts/acceptance.sh` | **21/21 acceptance checks** (7 scenario-specific checks added to `cliDemoSmoke`) |
| `./scripts/demo.sh` | extended to the approved 14-step scenario — **all 10 outcomes** in the output, verified line by line against the approved table |
| `./scripts/coverage.sh` | JaCoCo 0.8.16, checksum OK, `--fail-if-no-tests` — **measured 96.1% line / 97.0% branch** (up from 95.8/97.0) |
| `bash -n scripts/*.sh` | clean |
| pre-fix probe | **not applicable** — Activity 12 is a demonstration enhancement, not a defect fix |

### After Activity 11 (second external-review fixes)

Executed with Corretto 25.0.5.1 LTS; all runs green:

| Command | Result |
|---|---|
| `./scripts/test.sh` | **107/107 JUnit tests** (was 101), checksum OK (6.1.3), `-Xlint:all -Werror` clean on main *and* test sources |
| `./scripts/acceptance.sh` | **21/21 acceptance checks** |
| `./scripts/demo.sh` | unchanged end-to-end output |
| `./scripts/coverage.sh` | JaCoCo 0.8.16, checksum OK, `--fail-if-no-tests` — **95.8% line / 97.0% branch** |
| `bash -n scripts/*.sh` | clean |
| pre-fix probe (HEAD `f0898e8`) | **5/5 defect-detecting tests FAIL**; F-05 contract test passes there **by design** (pinning, not detection) |

Coverage progression (JaCoCo, line / branch):

| Stage | Line | Branch |
|---|---|---|
| Baseline (before coverage work) | 59.1% | 60.3% |
| After Activity 6 (coverage increase) | 94.6% | 93.3% |
| After Activity 9 (review fixes) | 94.9% | 96.3% |
| After Activity 10 (first external-review fixes) | 95.5% | 96.8% |
| **After Activity 11 (second external-review fixes)** | **95.8%** | **97.0%** |

Per-class after Activity 11: registry 100%, `CourseOffering` 100% (now
including the normalization branches), `EnrollmentResult` 100%,
`EnrollmentSnapshot` 100% (including the new invariant branches),
`EnrollmentOutcome` 100%, CLI command enum 100%, `EnrollmentService` 96.7%
line (the 2 missed lines remain the documented defense-in-depth
capacity-restore guard), `RegistrationCli` 85.5% line (the 8 missed lines
remain the `System.exit(2)`/exact-arity paths exercised only by
uninstrumented subprocesses).

### After Activity 10 (external-review fixes)

Executed with Corretto 25.0.5.1 LTS; all runs green:

| Command | Result |
|---|---|
| `./scripts/test.sh` | **101/101 JUnit tests** (was 87), checksum OK (6.1.3), `-Xlint:all -Werror` clean on main *and* test sources |
| `./scripts/acceptance.sh` | **21/21 acceptance checks** |
| `./scripts/demo.sh` | unchanged end-to-end output |
| `./scripts/coverage.sh` | JaCoCo 0.8.16, checksum OK — **95.5% line / 96.8% branch** |
| pre-fix probe (HEAD `3d05aab`) | **9/9 regression tests FAIL** against pre-fix sources, incl. 530 torn reads observed by the F-02 stress test |

Coverage progression (JaCoCo, line / branch):

| Stage | Line | Branch |
|---|---|---|
| Baseline (before coverage work) | 59.1% | 60.3% |
| After Activity 6 (coverage increase) | 94.6% | 93.3% |
| After Activity 9 (review fixes) | 94.9% | 96.3% |
| **After Activity 10 (external-review fixes)** | **95.5%** | **96.8%** |

Per-class after Activity 10: registry 100% (back to full after covering the
two new snapshot-write branches), `CourseOffering` 100%, `EnrollmentResult`
100%, `EnrollmentSnapshot` 100%, `EnrollmentOutcome` 100%, CLI command enum
100%, `EnrollmentService` 96.7% line (the 2 missed lines are the documented
defense-in-depth capacity-restore guard, reachable only via a registry
reentering the service mid-lookup — kept deliberately), `RegistrationCli`
85.5% line (the 8 missed lines are `System.exit(2)`/exact-arity paths,
exercised by subprocess tests which the parent JVM's JaCoCo agent does not
instrument).

### After Activity 9 (review fixes)

Executed with Corretto 25.0.5.1 LTS; all runs green:

| Command | Result |
|---|---|
| `./scripts/test.sh` | **87/87 JUnit tests** (was 62), checksum OK (6.1.3), `-Xlint:all -Werror` clean on main *and* test sources |
| `./scripts/acceptance.sh` | **21/21 acceptance checks** (was 16) |
| `./scripts/demo.sh` | unchanged end-to-end output |
| `./scripts/coverage.sh` | JaCoCo 0.8.16, checksum OK |
| pre-fix probe (`git show 1762e9a`) | **8/8 regression tests FAIL** against pre-fix sources — they genuinely detect the defects |

Coverage progression (JaCoCo, line / branch):

| Stage | Line | Branch |
|---|---|---|
| Baseline (before coverage work) | 59.1% | 60.3% |
| After Activity 6 (coverage increase) | 94.6% | 93.3% |
| **After Activity 9 (review fixes)** | **94.9%** | **96.3%** |

Per-class after Activity 9: registry 100%, `CourseOffering` 100%,
`EnrollmentResult` 100%, `EnrollmentSnapshot` 100%, `EnrollmentOutcome` 100%,
CLI command enum 100%, `EnrollmentService` 96.6% line / 97.2% branch,
`RegistrationCli` 84.0%. Uncovered remainder: the CLI's `System.exit(2)`
paths (exercised by subprocess tests, which the parent JVM's JaCoCo agent
does not instrument) and the one defense-in-depth capacity-restore guard in
`promoteFromWaitlist` (reachable only via a registry reentering the service
mid-lookup — documented, kept deliberately).

### After Activity 6 (coverage increase)

Executed with Corretto 25.0.5.1 LTS; all runs green:

| Command | Result |
|---|---|
| `./scripts/test.sh` | **62/62 JUnit tests** (was 24), checksum OK (6.1.3) |
| `./scripts/acceptance.sh` | **16/16 acceptance checks** (was 12) |
| `./scripts/demo.sh` | unchanged end-to-end output |
| `./scripts/coverage.sh` | JaCoCo 0.8.16, checksum OK |

Coverage before/after (JaCoCo, line coverage):

| Class | Before | After |
|---|---|---|
| `EnrollmentService` | 98.0% | **100.0%** |
| `RegistrationCli` | 0.0% | **84.0%** |
| `EnrollmentResult` | 44.4% | **100.0%** |
| `InMemoryPrerequisiteRegistry` | 65.4% | **96.4%** |
| `EnrollmentSnapshot` | 87.5% | **100.0%** |
| `CourseOffering` | 100.0% | **100.0%** |
| **TOTAL (line)** | **59.1%** | **94.6%** |
| **TOTAL (branch)** | **60.3%** | **93.3%** |

Uncovered remainder: the CLI's `System.exit(2)` argument-error paths (noted
above under Activity 6) and a handful of defensive `IllegalArgumentException`
branches in the registry's ID validation.

### Activity 5 evidence: Java 25 + JUnit 6.1.3 migration

Executed with Corretto 25.0.5.1 LTS (`javac 25.0.5.1`, `--release 25`, no
preview features, `-Xlint:all -Werror` clean):

**1. `./scripts/acceptance.sh`** — zero-dependency runner:

```
Using JDK from java_home: .../amazon-corretto-25.jdk/Contents/Home
Compiling production sources and acceptance runner with javac 25.0.5.1...
PASS: available capacity
PASS: full capacity and waitlist
PASS: duplicate requests
PASS: FIFO promotion
PASS: skip newly ineligible queue head
PASS: eligibility update preserves queue position
PASS: removed learner re-requests at tail
PASS: prerequisite failure
PASS: invalid and repeated drops
PASS: waitlist cancellation
PASS: concurrent capacity and uniqueness
PASS: concurrent duplicate requests
PASS: 12 acceptance checks.
```

**2. `./scripts/test.sh`** — pinned JUnit 6.1.3 jar (SHA-256
`e62b96ac475dbcde8599ea905d088f65d90778f86e259b856a49fa5c4ea256ec`,
verified against Maven Central's published SHA-1 `bb65bef57072d36433e8a863016163858c926113`):

```
Checksum OK: lib/junit-platform-console-standalone-6.1.3.jar
Compiling main sources with javac 25.0.5.1...
Compiling test sources...
Running JUnit suite...
[        5 containers found      ]
[        24 tests found           ]
[        24 tests successful      ]
[         0 tests failed          ]
```

**3. `./scripts/demo.sh`** — CLI demonstration (two-seat offering):

```
enroll ASHA  -> ENROLLED
enroll BEN   -> ENROLLED
enroll CARA  -> WAITLISTED   (offering full)
enroll DAN   -> WAITLISTED   (queue: CARA, DAN)
enroll ASHA  -> ALREADY_ENROLLED   (duplicate, no change)
drop ASHA    -> DROPPED_AND_PROMOTED(CARA)   (CARA promoted, DAN keeps order)
drop ASHA    -> NOT_ENROLLED   (repeated drop, no change)
drop DAN     -> WAITLIST_CANCELLED   (cancels waitlist entry)
final state  -> enrolled=[BEN, CARA], waitlisted=[]
```

### Historical: original build (Java 17 target on OpenJDK 21.0.7, JUnit 1.10.2)

Kept for candor — these were the results of Activities 1–4 before the
Activity 5 migration:

**1. `./scripts/acceptance.sh`** — zero-dependency runner:

```
PASS: available capacity
PASS: full capacity and waitlist
PASS: duplicate requests
PASS: FIFO promotion
PASS: skip newly ineligible queue head
PASS: eligibility update preserves queue position
PASS: removed learner re-requests at tail
PASS: prerequisite failure
PASS: invalid and repeated drops
PASS: waitlist cancellation
PASS: concurrent capacity and uniqueness
PASS: concurrent duplicate requests
PASS: 12 acceptance checks.
```

**2. `./scripts/test.sh`** — pinned JUnit 5 jar (SHA-256 verified against the
checksum recorded in the script, which itself matches Maven Central's
published SHA-1):

```
Checksum OK: lib/junit-platform-console-standalone-1.10.2.jar
...
[        24 tests found           ]
[        24 tests successful      ]
[         0 tests failed          ]
```

24 tests: 21 in `EnrollmentServiceTest` (capacity, full/waitlist, duplicates,
sequential FIFO exact order, prereq failure at request, ineligible-head
removal, eligibility update preserving position, removal not restoring
position, seat vacancy, no enrollment revocation, invalid/null/blank IDs,
unknown drop, repeated drop, waitlist cancellation, re-enrollment after drop,
snapshot immutability, offering validation, registry failure during
promotion) and 3 in `ConcurrencyTest` (50 learners/capacity 5 safety
invariants, concurrent duplicate enrollment, concurrent duplicate waitlist
joins).

**3. `./scripts/demo.sh`** — CLI demonstration (two-seat offering):

```
enroll ASHA  -> ENROLLED
enroll BEN   -> ENROLLED
enroll CARA  -> WAITLISTED   (offering full)
enroll DAN   -> WAITLISTED   (queue: CARA, DAN)
enroll ASHA  -> ALREADY_ENROLLED   (duplicate, no change)
drop ASHA    -> DROPPED_AND_PROMOTED(CARA)   (CARA promoted, DAN keeps order)
drop ASHA    -> NOT_ENROLLED   (repeated drop, no change)
drop DAN     -> WAITLIST_CANCELLED   (cancels waitlist entry)
final state  -> enrolled=[BEN, CARA], waitlisted=[]
```

## Review boundary

This package was produced by an AI agent in a single session with the
candidate directing scope and policy decisions. The executed suites are
executable verification evidence, but they do not replace the candidate's own
review: before submission the candidate should read `EnrollmentService` and
the tests, confirm the one-active-membership and skip-and-remove assumptions
fit the brief, and be prepared to explain why a single intrinsic monitor
(`synchronized`) is sufficient only for one JVM instance.

Two **fresh-context, read-only AI reviews** were subsequently run as separate
subagents with no memory of the implementation (Activities 7 and 8 — an
independent senior-engineering review and an adversarial test-scenario
review), and their findings were triaged and fixed in Activity 9. **Two
external independent reviews of the delivered archive** then followed
(read-only, outside this session: Activity 10 — two P1s plus smaller items;
Activity 11 — two P2s plus hardening items after confirming the P1s fixed),
each re-running the suites itself (on JDK 21, explicitly not replacing our
JDK-25 script runs) and all findings confirmed and fixed. An **external
review of the proposed demo extension** (Activity 12) approved it with four
adjustments — one unnecessary operation removed, an exact execution order
fixed, two explicit prints required, and scenario-specific assertions
required — all adopted; it verified the proposal against the actual code and
correctly noted the demo change had not yet been implemented at review time.
Two further **external feedback rounds** then shaped later work: the
capacity framing (Activity 13 — recommendation partially pre-satisfied, the
already-existing coverage reported honestly, only the gap actually present
added) and the final vacancy scenario (Activity 15 — "add only this," other
candidates explicitly rejected as tests/JShell material). Each recommendation
was verified against the code before adoption, and rejections are recorded
with reasons rather than silently dropped.
These reduce (but do not eliminate) same-conversation bias. The plan reviews
and every external archive review (Activities 2, 3, 5, 10–13, 15) came from
**ChatGPT (GPT-6)** — a different provider and model family from the
implementer, **OpenCode CLI (MiMo-V2.6-Flash)** — while the fresh-context
subagent reviews (Activities 7 and 8) ran on the implementer's own model and
therefore share its biases. **No separate human reviewer has reviewed this
artifact.**
