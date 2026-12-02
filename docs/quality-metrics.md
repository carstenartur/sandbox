# Published quality reports

The README badges are generated from the machine-readable reports of the complete Maven verification. JaCoCo remains the sole coverage measurement.

## Established report processors

[`mikepenz/action-junit-report@v6`](https://github.com/mikepenz/action-junit-report) reads the Surefire and Failsafe `TEST-*.xml` files. The action supports nested test suites and supplies the `total`, `passed`, `skipped`, and `failed` values used for the test badge and report index.

[`cicirello/jacoco-badge-generator@v2`](https://github.com/cicirello/jacoco-badge-generator) reads the aggregate JaCoCo CSV report:

```text
sandbox_coverage/target/site/jacoco-aggregate/jacoco.csv
```

It generates the Shields-compatible instruction-coverage endpoint directly.

The Maven-tested `CoverageReportConverter` validates the measured JaCoCo source lines and retains a Cobertura evidence file. It preserves module identity, requires versioned source paths, and rejects missing, ambiguous, duplicate or lost line data by checking the original JaCoCo LINE counters. Its command then fails if aggregate line coverage is below **63%**, comparing exact counts without rounding. Empty or inconsistent reports fail validation. PR coverage builds use the exact PR head.

This check runs directly in CI. It does not depend on the native GitHub Code Quality upload service, which GitHub [documents for Team and Enterprise Cloud](https://docs.github.com/en/code-security/concepts/code-quality/code-quality). JaCoCo remains the sole coverage measurement; conversion retains the existing measured lines.

## Required coverage check

Require the GitHub Actions check **Build and verify/publish metrics** alongside **Maven verification** in the ruleset for `main`. Coverage runs on every pull request to `main`, including documentation-only changes, so the required check cannot be left pending by workflow path filters. Build, test, report-validation or threshold failures make this check fail.

When replacing a native **Restrict code coverage** rule, first validate this implementation in CI and add the coverage job as a required status check. Only then remove the native rule: its 63% threshold is enforced by the required JaCoCo check. **Require code scanning results** and **Require code quality results** are separate rules and do not enable coverage uploads.

## Required code findings

The approved technical ruleset configuration requires **CodeQL**, **Spotbugs (reported by Codacy)** and
**Checkstyle (reported by Codacy)**, with alerts and security alerts set to
**All**. CodeQL and Codacy run for every pull request to `main`, including
documentation changes. Codacy's scanner runs without a project token on forks;
publishing a report never substitutes for the required analysis result.
The Codacy workflow validates the complete reported run set and its successful
invocation evidence before uploading. Missing or incomplete results, failed
analysis, unsupported extra runs and failed required uploads make the reporting
job fail; it never truncates the result set to fit the available upload steps.

The required Maven and metrics checks also execute the local Java occurrence
gate described in [the build reference](../.github/copilot-ref-build.md).
Native compiler, SpotBugs and Checkstyle failures block verification. Existing
source-specific findings are versioned legacy debt, not repaired vulnerabilities;
new occurrences and incomplete evidence are rejected. Cleanup fixtures retain
their independent before/after compiler-diagnostic assertions.

After the implementation passes exact-head verification, the technical quality
requirements must be saved without an administrator bypass. Formal approval is
maintained by the separate review ruleset. Required-status branch freshness stays
disabled, avoiding a full base rebuild after every unrelated merge. The saved
GitHub configuration must be checked as part of final integration.

## Build and report publication

The workflow runs the complete verification with:

```bash
xvfb-run --auto-servernum ./mvnw \
  -Dtycho.localArtifacts=ignore \
  -Pjacoco,reports,product,repo,benchmark,cli-dist,maven-plugin \
  clean verify
```

The Maven `reports` profile creates each available `target/site/surefire-report.html`. The workflow copies those generated module sites and the aggregate JaCoCo HTML report into one publication tree.

The published quality tree also contains:

```text
badges/tests.json
badges/coverage.json
badges/duplication.json
quality-summary.json
tests/index.html
coverage/index.html
```

The test and coverage metrics come from the report actions.

## Java duplication report

The `reports` profile also runs PMD's Copy/Paste Detector once across the Maven reactor at `verify`. It compares Java production sources in Eclipse plug-ins and Maven modules with a minimum match of 100 tokens. CPD findings are advisory.

Run `./mvnw -Preports verify` from the repository root. The HTML report with modules, files, and line numbers is at `target/duplication-report/cpd.html`, and the XML is at `target/cpd.xml`.

The quality workflow retains both reports as evidence. Successful `main` runs publish the HTML report at [`duplication/cpd.html`](https://carstenartur.github.io/sandbox/duplication/cpd.html) and publish the number of duplication groups from the CPD XML as `badges/duplication.json`. The CPD badge at the top of the README opens the HTML report.

## Verification and provenance

Pull requests exercise the complete build, report collection, badge generation, and staging path without changing GitHub Pages. Successful `main` runs publish the staged tree to `gh-pages`. Scheduled runs without a commit in the preceding 24 hours retain the last verified publication.

`quality-summary.json` records the source commit, generation timestamp, JUnit action totals, and instruction-coverage percentage. Failed builds retain available reports as a rerun-safe workflow artifact and cannot replace the last successful public values.

The headline test count covers the reports produced by this canonical reactor run. Specialized compatibility, screenshot, distribution, and upstream workflows remain separate signals because they can execute overlapping tests.
