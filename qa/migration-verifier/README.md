# Check a JUnit migration without installing Eclipse

Run the same build and selection twice, saving each clean set of JUnit XML reports in a different directory. The source change can come from any tool. From the Sandbox root build the standalone JAR on Java 25.

```sh
./mvnw -f qa/migration-verifier package
java -jar qa/migration-verifier/target/migration-verifier.jar \
  --baseline /tmp/original --migrated /tmp/candidate --output /tmp/comparison.json
```

Exit 0 means matching evidence. Exit 1 reports a difference or insufficient evidence. Exit 2 indicates invalid arguments or an I/O failure. Check the exit code before reading the reports. The JSON file retains all unexpected differences. Its Markdown companion shows up to 50 entries per side and is appended to the Actions job summary when configured.

Every test needs a class and invocation name. The comparison preserves repetitions, outcomes, skips and reported exception types. Malformed reports, mixed results under one identity, failed tests, empty inventories and all-skipped runs fail the check. Keep XML report directories separate from unrelated XML files.

Use `--mapping reviewed.json` only for explained changes. A mapping contains `{"renames":{"pkg.T#old":"pkg.T#new"},"allowedMissing":[],"allowedAdded":[]}`. Renames are exact including parameter suffixes. Never merge identities. The two policy lists in this example are empty by design. Nonempty lists permit glob exceptions to matching and should be reviewed as carefully as code.

Matching reports cannot detect an assertion that stopped checking its input, a swallowed exception or a resource that never closes. Include a deliberately wrong value and check setup, test and teardown events when evaluating such migrations. Verify the build exit code separately and retain its original compiler diagnostics.

## Verify one reviewed package

1. Save a clean, passing baseline and run the [project-wide application](../../sandbox_cleanup_application/README.md#reviewing-a-junit-migration-in-batches) in check mode with `--batch-max-files 10`. Keep its JSON and review one package including prerequisites.
2. On the same checkout apply exactly that ID and receipt with the same profile and limit. Save the separate apply report. Rebuild and test the resulting sources with identical settings. Stop on any build failure.
3. Add both options to the comparison command.

```sh
java -jar qa/migration-verifier/target/migration-verifier.jar \
  --check check.json --apply apply.json \
  --baseline /tmp/original --migrated /tmp/candidate --output /tmp/comparison.json
```

A successful comparison identifies the selected batch in both outputs. A stale receipt, changed profile, unreviewed path or failed cleanup invalidates the run before publishing a comparison. Use fresh output paths. The verifier checks the supplied files for consistency. The caller must collect XML from the matching builds. The reports do not attest the origin of test results. Re-plan after every application.

## Review inherited tests and custom runners

Compare the invocations reported for every concrete subclass. For example, renaming
`Cash#price[0]` leaves `Money#price[0]` and `Cash#price[1]` unchanged. Inspect the
actual XML before mapping parameter names. If a runner collapses multiple cases
into a single display name, counts alone cannot identify which inputs ran.

Port a custom JUnit 4 runner directly when it controls discovery, constructs test
instances or changes lifecycle order. Check its behavior with a focused Jupiter
extension or test template and a deliberately failing case. Keep the affected
class on Vintage until the replacement reproduces those observations.

The verifier rejects XML files reused through hard links or symbolic links, even
under different filenames. Separate copies of one run cannot be distinguished
from two identical runs. Retain the build commands and logs with the PR summary.
