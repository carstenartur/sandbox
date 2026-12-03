# Bouncy Castle qualification implementation plan

> **For agentic workers:** Use superpowers:subagent-driven-development or superpowers:executing-plans to implement each task and review the integrated changes.

**Goal:** Close the compiler-warning and Bouncy Castle cleanup coverage gaps with executable Maven/JUnit gates.

**Architecture:** Extend existing QA fixtures, exact compiler diagnostic checks and source-profile inventories. Keep upstream-source adaptation separate from mathematical archive scanning. Reuse the released SDK and existing runtime caches.

**Tech Stack:** Java 25, JUnit, Maven, Eclipse/JDT, JGit, native Bouncy Castle build.

**Spec:** `docs/superpowers/specs/2026-12-03-bouncy-castle-qualification-design.md`

## Global Constraints

- Java 25, Regelsuche 0.5.4 and the existing Eclipse baseline remain in use.
- Maven/JUnit owns assertions and local entry points; workflows only invoke them.
- Reuse cached dependencies and pinned JGit fixtures. No new Python automation.
- Preserve type-safe Charset APIs, behavior-profile consent and exact Undo.
- Do not modify upstream tests to obtain passing output or claim skipped inputs pass.
- Crypto qualification establishes stated source/compiler/behavior properties; it must not label runtime samples a proof of constant-time execution.
- Keep review changes small; split independent changes before exceeding policy.

## Review Focus

- A previously unselected source with compiler errors must fail the selected qualification.
- Multi-release source entries must use the intended language/classpath view without silently dropping files.
- Non-PDE upstream dependencies must come from the real build and include transitively dependent callers.
- Profiles with no edits must still execute their registered cleanup and retain baseline identity.
- A successful process with missing tests, missing profiles or changed upstream tests must fail acceptance.

## Task 1: Strict standalone mathematics compilation

**Files:** `qa/math-optimization/pom.xml`; warning-producing Java sources selected by that POM; focused build-contract tests if needed.

**Interfaces:** Preserve all existing Java APIs and test entry points. Do not edit `ProjectMathScan.java`, `CorpusFiles.java` or their tests without coordination with Task 2.

- [x] Reproduce the current complete compile/testCompile warnings with `-Xlint:all -Werror`.
- [x] Make these options the default for all selected main and test sources, removing redundant selected-only compiler executions.
- [x] Repair reported warnings with typed code and precise resource handling, retaining behavior.
- [x] Verify a clean full standalone Maven test run and a deliberate warning rejection.
- [x] Report changed paths, meaningful red/green evidence and any unresolved warning individually.

## Task 2: Complete archive-source qualification

**Files:** `qa/math-optimization/src/main/java/org/sandbox/math/qa/ProjectMathScan.java`, `CorpusFiles.java`, relevant source-scan tests and narrow supporting types.

**Interfaces:** Preserve existing six-argument scanner invocation and report identity. Coordinate POM edits with Task 1; do not change global warning configuration.

- [x] Reproduce the ten BC 1.85.2 parse failures from the pinned archive and identify each cause.
- [x] Add failing tests for correct source selection/context and failure on remaining selected parse errors.
- [x] Resolve source-context/language issues without removing selected sources or weakening compiler diagnostics.
- [x] Ensure a receipt distinguishes complete successful qualification from failures and the process fails on incomplete qualification.
- [x] Run focused tests and both real BC corpus profiles, retaining diagnostics/counts.

## Task 3: Bouncy Castle in the general cleanup corpus

**Files:** `qa/upstream-cleanups/src/test/java/org/sandbox/qa/cleanup/UpstreamCleanupTest.java`; `src/testFixtures/CorpusApplication.java`; a focused BC adapter/test where necessary; `qa/upstream-cleanups/pom.xml` and README.

**Interfaces:** Add a `bc` family using the same 31 profiles, 25 registered cleanup inventory, strict diagnostic scope and exact restoration contract. Pin actual upstream source; obtain source sets/dependencies from the native build. Preserve existing `core`, `ui`, `swt` behavior.

- [x] Test BC family selection, source identity, project/source-set inventory and missing-input rejection.
- [x] Adapt the real BC source sets into the existing Eclipse cleanup fixture.
- [ ] Run every profile from a clean baseline; retain original/generated source and check all affected callers.
- [ ] Execute and compare real upstream builds/tests on the applicable generated source sets; fail missing or changed tests.
- [ ] Fix cleanup bugs exposed by the corpus using the smallest reproducing regression tests.
- [x] Document a local Maven command and exact completed coverage, including remaining constraints honestly.

## Task 4: Integration and review

- [ ] Run the combined standalone suites and actual BC qualification with the final source/runtime identity.
- [x] Obtain independent review of warning enforcement, source completeness and the native harness implementation; full behavioral execution remains open.
- [x] Fix concrete review findings; keep separate reviewable changes where required.
- [x] Publish independent PRs against main: mathematics #2053 and native harness draft #2054, with remaining scope stated precisely.

## Verified checkpoints, 3 December 2026

Tasks 1 and 2 are published separately in PR #2053. Integrated Java 25
`clean verify -Pbc-corpus,bc-benchmark` passed: 1,468 successful tests, 17 existing
opt-in skips, zero failures/errors and zero Maven compiler warnings. Both profiles
parsed all 3,136 selected BC archive sources, including 27 versioned entries.
JMH completed all eight original/generated pairs; timing intervals overlap.

Task 3 has a working native compilation model (38 populated compiler contexts,
eight empty contexts, ten JAR tasks), and all 38 JDT baselines have zero errors.
The actual editable JDT sets match 9,053 context memberships / 6,836 physical
Java files. A shipped Apply regression distinguishes two explicit inputs from
one selected overlay with an implicit-only binding source. Guard regressions
cover skipped compilation, missing/all-skipped tests, source/vector identity,
per-task warnings and inherited non-English diagnostics. The implementation has
an independent review; these checkpoints are not full cleanup qualification.

A Core matrix attempt with the raised unit budget completed eight passing
profiles and one failing combined profile before the process was killed during
the tenth profile (exit 137). All 10,008 prepared inputs remained byte-identical.
The combined profile exposed a real
`Arrays.stream` import collision, which is being fixed separately. It also
exposed different warning settings between planning and verification. The BC
project now uses the verifier's complete optional-warning policy. An installed
product Apply regression reproduces the extra SM4 method-static warning with
the previous settings and proves byte-identical holdback with the shared policy.
The bounded 4,096-unit planning override accommodates the largest native context
without changing the existing byte limits or diagnostic acceptance criteria.

Full acceptance still requires all 1,178 Apply/restore results against the exact
proposed product and the eleven native test tasks for the baseline and every
distinct changed delta. The pinned test-data working tree alone is 4.65 GiB;
the current execution environment cannot hold it together with the required
sources, builds and evidence. No partial vector checkout counts as acceptance.
