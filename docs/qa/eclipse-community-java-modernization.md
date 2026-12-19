# Editorial QA: Beyond Quick Fixes

[Article](../articles/eclipse-community-java-modernization.md) · Evidence reviewed 19 December 2026

This review checked the published release, existing CI reports and original Eclipse captures. It is not a new execution of the article on an installed release.

## Release and attribution

- [Sandbox 1.3.12](https://github.com/carstenartur/sandbox/releases/tag/v1.3.12) resolves to `55729e775c58bf67d32bfdcd73fcfb1f24ac7277`. The [release record](https://github.com/carstenartur/sandbox/releases/download/v1.3.12/release-evidence.json) names the versioned p2 site. The [distribution report](https://github.com/carstenartur/sandbox/releases/download/v1.3.12/verification.json) lists the JUnit, TriggerPattern and mathematics features at 1.3.12 on Eclipse 2026-12, Linux GTK x86_64. The [published p2 directory](https://github.com/carstenartur/sandbox/tree/gh-pages/releases/1.3.12) contains the repository metadata and a matching verification report.
- The [patched JDT UI host](https://github.com/carstenartur/sandbox/blob/v1.3.12/docs/patched-jdt-ui-delivery.md) in Figure 2 is separate from the standard installation. The [cleanup review action](https://github.com/carstenartur/sandbox/blob/v1.3.12/GITHUB_ACTIONS.md) proposes Java-only edits, not the four-file operation.
- [eclipse-jdt/eclipse.jdt.ui#55](https://github.com/eclipse-jdt/eclipse.jdt.ui/pull/55) merged on 10 June 2022. Its commits credit Carsten Hammer and Jeff Johnston. The article makes no product endorsement or comparative performance claim.

## Rechecking the migration

The [strict run, 14–15 December](https://github.com/carstenartur/sandbox/actions/runs/49415024009) used **pre-release** Sandbox revision `41d2a7013a63385fc1f56d7d6e7175a443aeabb5`, Java 25.0.5 and the [JDT UI R4_40 source](https://github.com/eclipse-jdt/eclipse.jdt.ui/tree/c922f757b27b7e2b6215db383cec5f8aafd13227) (Eclipse 2026-06). This older test project is not the Sandbox runtime baseline. The [strict profile](https://github.com/carstenartur/sandbox/blob/v1.3.12/qa/upstream-jdt/junit4-to-jupiter.properties) matches the release copy.

| Evidence from `jdt-ui-junit4-strict-evidence-1354` | Finding |
| --- | --- |
| `cleanup-check-report.json`, `cleanup-apply-report.json`, `migration.patch` | Both modes reported 116 changed files and no errors. The patch covers 115 Java files and `META-INF/MANIFEST.MF`. Its SHA-256 matches the coordinated preview record. |
| `ConvertLoopOperationTest.java` | The saved before/after files were byte-identical. Both reports recorded `PARAMETERIZED_HIERARCHY_OUTSIDE_SCOPE`, **not** the `PARAMETERIZED_FIELD_INJECTION` named by the [fixture specification](https://github.com/carstenartur/sandbox/blob/v1.3.12/qa/upstream-jdt/jdt-ui-junit4-corpus.json). The article reports the observed decision, not a universal diagnostic. |
| `TEST-org.eclipse.jdt.ui.tests.AutomatedSuite.xml` in both phases | Both headers say 3,597 tests and 10 skips. Both files contain 3,975 individual cases and 11 skips. The article uses the [comparator's per-case counts](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_common_test/src/org/sandbox/jdt/triggerpattern/test/policy/JUnitXmlInventoryComparator.java#L180-L206), not unique method counts. |
| `test-inventory-comparison.json` | `PASS`: 3,964 passed, 11 skipped, 0 errors, 0 failures in each phase. No unexpected missing or added entries. Inventory SHA-256: `3bf4d81e54c772729eb75646da3549f40c6226568036178c3cda1bb30349f5f4`. |

CI artifacts expire. For a fresh comparison follow the [pinned JDT UI replay](https://github.com/carstenartur/sandbox/blob/v1.3.12/qa/upstream-jdt/README.md#junit-4-to-jupiter-on-pinned-jdt-ui) in strict mode. Compare the new reports with their own `provenance.json` before citing them.

## Screenshots and examples

All three full-size PNGs were visually inspected. Their release URLs returned `image/png` and their SHA-256 digests matched the repository and the respective CI artifacts. GitHub's Markdown renderer resolved the three images, alt text and full-size links. No Help baseline was edited.

| Figure | What the evidence establishes |
| --- | --- |
| [1. StringsTest](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_junit_cleanup_help/images/junit-strings-pinned.provenance.json) | [Native preview run](https://github.com/carstenartur/sandbox/actions/runs/49415024009/job/152129030002): `PinnedJUnitPreviewSWTBotTest` passed. The two import edits match the tested patch. `removeTrailingCharacters` passed in both XML reports. The message-order example is a separate regression. |
| [2. Shared fixture](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_junit_cleanup_help/images/junit-workspace-setup-pinned.provenance.json) | `PinnedCoordinatedJUnitPreviewSWTBotTest` passed in the same job. Three Java sources and one manifest were selected; the superclass was not. The test checks Apply, diagnostics, Undo and exclusion. The two consumers had seven and five passing cases in each phase. |
| [3. Rule authoring](https://raw.githubusercontent.com/carstenartur/sandbox/v1.3.12/sandbox_triggerpattern_help/images/new-hint-rule-wizard.png) | [Help run, 15 December, attempt 2](https://github.com/carstenartur/sandbox/actions/runs/49431313089/job/152275183355) ran `captureNewHintRuleWizard`. The screenshot shows manual entry and language validation, not a successful project trial. |

The [15 December Maven reports](https://github.com/carstenartur/sandbox/actions/runs/49472630819) show no failures, errors or skips in `MigrationAssertionsTest` (11), `NewRuleWizardPageTest` (19), `ProjectRulePreviewTest` (1) and `ProjectRuleRefactoringTest` (39). These cover message ordering, authoring, cancellation, stale previews, compiler errors and Undo. The charset caller regression uses a `String` constructor, not the article's `getBytes` draft.

## Before submission

1. On a fresh Java 25 / Eclipse 2026-12 installation, confirm p2 access and repeat the one-test exercise. Record the discovered method before and after, and verify Undo. Live p2 access was not confirmed from the review environment.
2. Replay the unsaved `String.getBytes` edit on a Java project. Check the resolved receiver, imports and exception handling. For `"\u00e9"`, expect UTF-8 `C3 A9` and unchanged ISO-8859-1 `E9`. Cancel must preserve the source; after Apply a second pass should offer no repeat edit. The byte values were checked independently, not by running this exact wizard trial.
3. Obtain author approval and agree on AI disclosure. Check the images and full-size links in the final Pages layout before submitting to Eclipse Community News or the newsletter.
