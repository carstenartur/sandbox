# Remaining security and quality alerts — implementation plan

> **For agentic workers:** Use executing-plans or subagent-driven-development for the assigned independent scope. Verify changes with Maven/JUnit and record actual results.

**Goal:** Recover the failed main distribution job and resolve each of the 149 live code-scanning alerts against main `75048f7eeb405af11fd1deeebc33e9b4580487a9`.

**Architecture:** Preserve public domain and AST contracts. Correct confirmed encapsulation defects and small private implementation issues; document each false positive or intentional API/design tradeoff individually. Do not change scanners, thresholds, or monitoring.

**Tech stack:** Java 25, Maven 3.9.16, Tycho 5.0.4, Eclipse 2026-09 / Platform 4.41, JUnit.

**Spec:** User request to fix red main and remaining 149 Security issues; AGENTS.md and .github/copilot-instructions.md. Inventory captured from all six GitHub code-scanning pages, matched to original SARIF artifact 15399526714 from run 46461175034.

## Global constraints

- Ordinary PR directly against main; no stacks or dependent feature bases.
- Preserve Java 25, strict diagnostics, typed APIs, StandardCharsets, serialization compatibility, AST identity and documented mutation contracts.
- Maven/JUnit owns semantic verification. No added Python workflows or shell assertion framework.
- No detector exclusions, severity changes, blanket suppressions or unreviewed dismissals.
- Keep the review slice below 1,500 changed text lines; split if necessary.
- Do not require fresh full rebuilds merely because main advanced; existing strict-freshness=false remains.
- Existing admin-bypass approval covers previous merged PRs only.

## Review focus

- Callback registry mutation must not bypass paired visitor configuration; returned views remain live.
- Returned PatternIndex mutation must not alter a processor's construction-time case-sensitivity setting.
- Original AST nodes, shared matches, collaborators and documented mining-state lists retain identity.
- SDK receipt expansion retains all validated artifact paths/checksums and excludes a JAR for a POM-only parent.
- Private renames and lookup relocation preserve factory dispatch, unsupported-node errors and map equality.

## Task 1: Main CI recovery

- [x] Diagnose exact failed Linux job 141997703129 in run 46461174943.
- [x] Confirm Maven Central HTTP 429 before compilation; Windows and main Maven tests succeeded.
- [x] Rerun only the failed Linux job once on unchanged main.
- [ ] Verify completed retry and current main aggregate, recording failures if any.

## Task 2: Encapsulation fixes

Files: HelperVisitor.java, BatchTransformationProcessor.java, PatternIndex.java only if necessary, and focused existing JUnit suites in sandbox_common_core.

- [x] Reproduce mutation of predicate/consumer registries and processor-owned case configuration with actual API tests.
- [x] Return unmodifiable live registry views; return an isolated same-type PatternIndex preserving rule/AST identity and captured configuration.
- [x] Verify new tests fail before the fix and pass after it; run relevant module tests.
- [x] Review existing caller and identity contracts before integration.

## Task 3: Narrow private implementation repairs

Files: ASTProcessor.java, ReferenceHolder.java, SdkBootstrap.java.

- [x] Rename private map nodetypelist to visitorsByType, retaining LinkedHashMap order.
- [x] Remove redundant delegating equals/hashCode methods from ReferenceHolder; retain inherited ConcurrentHashMap behavior.
- [x] Expand qualified SDK file paths with one JAR-map lookup per artifact; preserve validated receipt behavior.
- [x] Run existing common-core and SDK bootstrap Maven tests; no implementation-mirroring tests for simple renames.

## Task 4: Internal contract and note repairs

Files: ComparisonRunTest.java, AstProcessing.java, VisitorEnum.java and private lookup callers; StatementContextTest.java, AppendOnlyArraySeedDetector.java, RewriteActionCatalog.java.

- [x] Generalize the private validation helper's iteration-only parameter without changing a public descriptor.
- [x] Move node-class-to-VisitorEnum lookup into VisitorEnum to remove the unnecessary factory back-reference.
- [x] Rename distinct private seed/schema factories; keep public method names.
- [x] Make per-test compilation units local in StatementContextTest.
- [x] Verify existing real factory, visitor, schema, seed-analysis and mining comparison tests.

## Task 5: Per-alert disposition and integration

- [x] Record all 149 alert IDs, rules, source evidence, decisions and exact dismissal reasons in one review ledger.
- [x] Keep source-fix alerts open until the normal scanner verifies their merged code.
- [x] Close reviewed false positives and accepted design/compatibility tradeoffs with evidence in GitHub; do not call these source fixes.
- [x] Independently review the combined patch, verify the meaningful Maven suites and diff size, and create one ordinary PR against main.
- [ ] Verify hosted required checks and current review requirements before integration; request any still-required approval only with the concrete tested PR ready.

## Review follow-up: selected-alternative import isolation

Independent source review of #3898 reproduced a real adjacent defect: parser-inferred imports were unioned across replacement alternatives, so an unselected unavailable type could make selected valid output uncompilable. Preserve explicit directives and public signatures, but bind inferred imports/static replacements to the selected alternative. Add failing behavioral JUnit coverage before the fix, verify core and cleanup behavior, and independently review the repair. The OCP public-signature advisory remains a separate compatibility disposition.

## Review follow-up: full infix operand classification

The #3618/#3540 source review found that InfixExpr ignored extended operands in string/numeric classification. Two new JUnit tests failed before the fix and now pass; full AST API/JDT adapter verification passes 232 tests. The public ordered List APIs stay unchanged. Both follow-up patches received independent source review.

Final review follow-up: ImportDirective.merge now preserves explicit provenance, including self-merge snapshots and read-only rejection order. Two RED regression failures became GREEN; 70 focused and all 1,719 common-core tests pass. Independent final review approves the exact follow-up.

## Hosted scanner follow-up

The initial PR #2044 scan at `248d9b3` verifies all eleven repair findings absent. It also exposes five new test/style findings and relocates #3898's parameter advisory into a new private helper. Address these concrete findings on the same PR: use Collection only for the private helper, presize the alternatives map, make test compilation units local, replace direct accessor lambdas with method references, and split the null/self-merge cases while retaining their assertions. Verify the affected common-core suite, independently review the diff, and compare the final hosted SARIF without changing detector settings. The main Linux retry has passed; no further retry is needed.

The follow-up passed independent source review, 92 focused tests, and all 1,720 common-core tests under Java 25. Public ImportDirective bytecode API comparison is unchanged. Final hosted checks and raw SARIF confirmation remain the integration gate.
