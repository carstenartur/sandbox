# Which tests actually ran after conversion?

On 29 December 2026 we ran two transformations on the same
[eight input files](https://github.com/carstenartur/sandbox/tree/6029452409e2ae835ab28f6f6c3bbc3525773b96/qa/migration-cases).
Seven classes run nine tests including a control. These are deliberately selected
regressions, not a representative sample. They cannot establish a tool ranking.
[IDEA and NetBeans](ide-protocol.md) have a replay protocol only. Neither IDE was run.

| Case | Sandbox with lifecycle safeguard | OpenRewrite testing recipes 3.44.0, isolated outputs |
| --- | --- | --- |
| #1167 | Custom rule stays on Vintage. Independent control moves to Jupiter. | JUnit 4 types missing. Control alone passes. |
| #1126 | Inherited data and subclass changed together. Both rows pass. | Provider and runner still need JUnit 4. |
| #1125 | Both constructor values available during setup. | Both rows fail in setup. |
| #1124 | Typed matcher stays on Vintage. | Matcher cannot accept the generated Throwable. |
| #1123 | Jupiter test passes. Existing Mockito calls retained. | Generated handle is undeclared. This differs from the original report. |
| #1207 | Both hooks stay on Vintage. Consolidate them before conversion. | Second hook ran before initialization. |

## Keep the denominator visible

* **Released Sandbox 1.3.12** changed six files. Rebuilding the full check patch
  produced [eight passes and one error](sandbox/full.json). Jupiter ran the two
  setup methods of #1207 in a different order. A separate [single-package run](sandbox/batch.json)
  selected just the control by ID and receipt. Its nine tests passed.
* **Local Sandbox correction** used the same CLI with the two
  [lifecycle changes](https://github.com/carstenartur/sandbox/commit/95df9e4f28ea99a3c97e6193862e5cddcba4e2d0)
  compiled into the JUnit bundle. Five files changed. Six invocations moved to
  Jupiter and three stayed on Vintage. The [comparison passed](sandbox/final.json)
  with four explicit parameter name changes, no exceptions for lost or added tests.
  The three refusals were `UNSUPPORTED_JUNIT4_RULE`, `EXPECTED_EXCEPTION_EXPECT_UNSUPPORTED`
  and `JUNIT4_LIFECYCLE_ORDER_UNPROVEN`. This is a partial conversion.
* **[OpenRewrite](openrewrite/README.md)** ran one recipe on the complete Maven
  project. It also modified dependencies. The transformed build stopped at 26
  compiler errors. The last column diagnoses unmodified subsets of this output
  with its generated POM. There is no combined post-migration test count.

### Control for dependency removal

Sandbox updates Java and leaves the build alone. To separate source edits from
recipe POM edits, we also compiled OpenRewrite's generated Java with the same
original two-engine fixture POM as Sandbox. Seven compilation errors remained
in #1123 and #1124. In isolation #1126 produced a parameter resolution error
and an invalid Vintage class. In #1167 the rule never opened, both checks failed
and the control passed. To repeat, point `case.sources` in the command below
at `checked/src/test/java` from the recipe run. For each isolation copy just
`cases/Issue<number>*.java` into a fresh source root, preserving `cases/`.

## Replay the Sandbox edits

Use JDK 25 and Maven. Set `CASES_CHECKOUT` to the pinned checkout above,
`VERIFIER` to the packaged [standalone JAR](https://github.com/carstenartur/sandbox/tree/c5ce2bae68e9215c8e26491ad476842e55ecd7fc/qa/migration-verifier)
and start in this directory. The supplied zero-context patches reproduce
the measured sources byte for byte. Use only a fresh copy of the exact inputs.

```bash
set -eu
q="$CASES_CHECKOUT/qa/migration-cases"
work=$(mktemp -d)
cp -R "$q/src/before/java" "$work/src"
mvn -f "$q" -Dvariant=before clean test
git -C "$work" apply --unidiff-zero "$PWD/sandbox/guarded.patch"
mvn -f "$q" -Dvariant=trial -Dcase.sources="$work/src" clean test
java -jar "$VERIFIER" --baseline "$q/target/before/surefire-reports" \
  --migrated "$q/target/trial/surefire-reports" --mapping "$q/expected.json" \
  --output "$work/verified.json"
```

To reproduce the release failure, also apply `sandbox/release-extra.patch`
in the scratch directory and run the trial build again. To regenerate edits,
import a copy as a Java project with `src` as source root, Java 21 API signatures
and the resolved test dependencies. Use [ProjectWideJavaCleanup](../../sandbox_cleanup_application/README.md)
with the [full migration profile](../upstream-jdt/junit4-to-jupiter.properties).
Check and review the patch before applying it. The measured sandbox used a
reduced indexing classpath. Full dependency resolution matters for binding-sensitive
changes. See also the [JDT UI packages](../jdt-ui-small-batches/README.md).
