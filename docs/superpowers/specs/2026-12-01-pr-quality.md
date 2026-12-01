# Prevent new PR quality findings

Carsten approved implementing the recommendation in the conversation on 2026-12-01.

## Required behavior

New errors, warnings and notes must be repaired or individually reviewed before merge. A successful analyzer process is insufficient: required reports must be present, complete and usable. Production and test sources are in scope, including Maven test classes and PDE test bundles. Existing cleanup before/after diagnostic assertions remain authoritative for transformed fixtures.

The essential Java checks run through Maven locally. GitHub invokes those checks and additionally requires CodeQL, Spotbugs (reported by Codacy), and Checkstyle (reported by Codacy), with both available alert thresholds set to All. Keep required Maven verification and quality metrics, keep strict branch freshness false, and separate non-bypassable technical checks from the existing formal-review rule.

## Design and alternatives

Use the existing Maven compilers and SpotBugs/Checkstyle plugins to produce native reports. A small Java helper checks each module at verify against a versioned multiset of reviewed findings. The helper is exercised by Maven/JUnit and runs with the required JDK through its source launcher, avoiding a bootstrap Maven-plugin dependency. Reports belong to their module, so parallel reactors do not depend on a final aggregate job.

GitHub-only protection was rejected as insufficient for local reproducibility. SpotBugs excludeBugsFile was rejected because it stores hashes in a set and hides additional occurrences with the same hash. A new compiler pipeline was rejected; native javac and ECJ outputs retain actual compiler inputs, language levels and classpaths.

The initial inventory is anchored to main d1f12fcf76363c0a904ea905efd2d7345f544e9c. The broader local scope is explicitly recorded as legacy debt; it is not misrepresented as the 149 individually reviewed hosted alerts or as repaired vulnerabilities. New QA helper source has no legacy allowances. Match per source/rule/context and retain multiplicity; removals require pruning obsolete allowances, and baseline changes require explicit review.

## Constraints

- Java 25; Tycho 5.0.4; preserve the Java 21 release of the compatibility module.
- Preserve StandardCharsets, public typed APIs and existing regression assertions.
- Maven/JUnit authority; no Python or shell implementation of semantic checks.
- Ordinary direct-main PR; no native stack and no trigger-only commit.
- No fresh base build for every PR; inventory the original main once.
- Full authoritative warning reports require clean compilation. A missing report is not an empty report.
- Keep report publication distinct from authoritative local validation.
- Do not silently add finding allowances or globally suppress a detector family.

## Acceptance evidence

Real negative examples must reject a new production finding, a new test finding, a duplicate occurrence, an identity replacement with unchanged total count, a missing/malformed report, and an analyzer failure reported inside XML. Reviewed unchanged occurrences and unrelated source-line movement remain accepted. Both compiler scopes are exercised. New metadata/path filters must not strand documentation or fork PRs.
