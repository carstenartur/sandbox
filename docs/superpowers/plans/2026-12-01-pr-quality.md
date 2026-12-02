# PR Quality Enforcement Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Reject new unreviewed Java quality findings before merge with locally reproducible Maven evidence.

**Architecture:** Native compiler and static-analysis reports are evaluated per module by a JDK-only Java helper at verify. Versioned occurrence baselines retain reviewed legacy debt without allowing new occurrences. GitHub code-scanning protection complements the Maven checks.

**Tech Stack:** Java 25, Maven 3.9.16, Tycho 5.0.4, JUnit 6.1.3, SpotBugs Maven 4.10.5.0, FindSecBugs 1.14.0, sb-contrib 7.7.4, Checkstyle 14.1.0.

**Spec:** `docs/superpowers/specs/2026-12-01-pr-quality.md`

## Global Constraints

- Java 25; preserve compatibility-module release 21, typed APIs and StandardCharsets.
- Maven/JUnit authority; no Python or shell semantic framework.
- Keep strict required-status freshness false; no per-PR rebuild of the base.
- Count occurrences, preserve individual decisions, and fail on incomplete analysis.
- Keep implementation reviewable; document generated-baseline exception before exceeding repository policy limits.

## Review Focus

- A new occurrence replacing another must fail even when total counts do not increase.
- Compiler output may be missing, truncated, incremental, or refer to duplicate basenames.
- Tycho test bundles and ordinary Maven test classes must both be covered.
- Static analyzers can return process success while reporting internal errors in XML.
- Documentation/fork PRs and baseline/config changes must receive dependable required results.

## Task 1: Occurrence baseline and native static-analysis reports

**Files:** `qa/code-quality/pom.xml`, `qa/code-quality/src/main/java/org/sandbox/quality/{Finding,QualityGate,StaticReports}.java`, matching JUnit tests, `qa/code-quality/baseline/`.

**Interfaces:** Immutable `Finding(String tool, String source, String rule, String identity)` keys; report readers return `Map<Finding,Integer>`. `QualityGate` exposes the per-module verify and inventory entry points and persists escaped TSV rows in deterministic order.

- [ ] Write and run failing tests for new identities, duplicate occurrences, same-count replacement, malformed baselines, missing/error XML and source movement. Expected: assertions fail before implementation.
- [ ] Implement secure native XML parsing and exact multiset comparison, with explicit obsolete-allowance diagnostics and no automatic new allowances.
- [ ] Verify `./mvnw -f qa/code-quality/pom.xml test`. Expected: all focused tests pass and real SpotBugs negative examples are rejected.
- [ ] Commit the reviewed component and evidence.

## Task 2: Native compiler report readers

**Files:** `qa/code-quality/src/main/java/org/sandbox/quality/CompilerReports.java`, matching JUnit tests.

**Interfaces:** `CompilerReports.read(Path root, Path module, Path target, Path mainClasses, Path testClasses, boolean eclipse)` returns `Map<Finding,Integer>` or throws on unusable expected evidence. javac logs: `quality-javac-main.log` / `quality-javac-test.log`; ECJ directories: `quality-ecj-main` / `quality-ecj-test`.

- [ ] Run failing tests with real javac/ECJ fixtures for main and test warnings, multiplicity, same-named source files, missing and truncated evidence. Expected: new or incomplete diagnostics are rejected.
- [ ] Parse native reports without an alternative compilation framework; retain full paths and source contexts, disable external XML entities/DTD loading.
- [ ] Verify the complete QA module. Expected: all tests pass, unchanged fixtures compare equal and new test diagnostics fail.
- [ ] Commit and review the task.

## Task 3: Maven lifecycle and trusted inventory

**Files:** root `pom.xml`, applicable standalone QA POMs, `qa/code-quality/baseline/`, `.github/copilot-ref-build.md`, `docs/quality-metrics.md`.

**Interfaces:** Native reports are generated after compilation, including test bytecode; the Java gate runs at verify. Inventory generation writes candidates to target and never silently edits approved baselines.

- [ ] Add native compiler report options, an unfiltered SpotBugs report with both detector plugins, Checkstyle validation and the per-module Java invocation.
- [ ] Inventory unchanged d1f12fc source once with the strict configuration; review scope/version differences and analyzer errors. New QA source must remain warning-free.
- [ ] Commit only explicit reviewed inventory records, with provenance and no broad detector-family exclusion.
- [ ] Run focused negative integration probes and Maven/JUnit verification. Expected: production/test violations and missing analysis fail; original source plus approved inventory passes.

## Task 4: Workflow coverage, hosted verification and GitHub rules

**Files:** `.github/workflows/{maven,codacy,codeql}.yml`, relevant existing workflow contract tests and quality documentation; GitHub rulesets.

**Interfaces:** Every main-targeted PR gets its required scanner result, including forks without private Codacy secrets. Technical checks have their own ruleset without an administrator bypass; the independent review rule remains.

- [ ] Correct trigger/scope handling and archive native reports on failure; keep workflows as Maven/environment adapters.
- [ ] Run policy tests and an independent whole-branch review; publish an ordinary direct-main draft PR with concrete validation and generated-data rationale if required.
- [ ] Resolve actual hosted failures/review findings on that branch, then mark ready after checks pass.
- [ ] Configure CodeQL/SpotBugs/Checkstyle All/All plus existing Maven/metrics as non-bypassable technical checks; verify saved rules and preserve strict freshness false.
- [ ] Integrate through normal authorized review requirements; only ask if a genuine unresolved approval boundary remains after all concrete work is complete.

## Recovery evidence, 2026-12-02

The published draft at `f37fa4cc2ce2e51ec379f7b0d1dc54483784ab4d`
activated verification without committing the initial inventory. Native Maven
reports correctly rejected the pre-existing findings; restored dependency caches
were available and were not the cause of those failures. Current main's merged
cache and benchmark repairs are retained in this branch.

Focused Maven/JUnit regressions now cover portable diagnostic paths, primary
SpotBugs source ownership, complete Checkstyle inputs, real annotation-generated
sources, pinned strict execution settings, standalone QA scope and complete
Codacy SARIF publication. Each newly exposed regression was observed failing
before its implementation. Native analyzer verification, the reviewed inventory
and exact-head hosted results remain required before completion.
