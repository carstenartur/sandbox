# Replaying the six JUnit cases in an IDE

**Source review only.** Neither IDE was run for this comparison. The
[article's assertion examples](../../docs/qa/eclipse-community-java-modernization.md#comparing-the-same-assertion)
cover individual calls. This protocol checks whole classes and their execution.

## Prepare a fresh copy for each IDE

Use the [migration cases](https://github.com/carstenartur/sandbox/tree/6029452409e2ae835ab28f6f6c3bbc3525773b96/qa/migration-cases)
at the same recorded commit for both runs. From that checkout's root, use JDK 25
and the same Maven installation. Keep the POM, including Vintage, unchanged.

```bash
trial=$(mktemp -d)
mkdir -p "$trial/project/src"
cp qa/migration-cases/pom.xml "$trial/project/"
cp -R qa/migration-cases/src/before "$trial/project/src/"
mvn -B -ntp -f "$trial/project/pom.xml" clean test
cp -R "$trial/project/target/before/surefire-reports" "$trial/baseline"
```

Check for nine passing invocations in seven test classes. Import the copied
POM, wait for indexing and verify that `src/before/java` is a test source root.
Record the IDE build, plugins, JDK, Maven version and inspection profile. Turn
off unrelated save actions. Keep the hand-written `after` sources outside the IDE.

## Try one built-in migration action

- **IntelliJ IDEA.** Enable [JUnit 4 test can be JUnit 5](https://www.jetbrains.com/help/inspectopedia/JUnit5Converter.html)
  under **Editor → Inspections → JUnit**. Inspect the test source root, save the
  findings and apply the class migration to all offered classes. Record conflicts
  and retain the [preview](https://github.com/JetBrains/intellij-community/blob/69f3bd2fc1129de9078ffd2540ab0cd0ef5b9e6e/plugins/junit/core/src/com/intellij/execution/junit/codeInspection/JUnit5ConverterQuickFix.kt#L83-L117).
- **Apache NetBeans.** Select the test root and open [Refactor → Inspect and Transform](https://netbeans.apache.org/tutorial/main/kb/docs/java/editor-inspect-transform/).
  Under **Single Inspection → Browse**, search for `JUnit` and `Jupiter`.
  Record the exact hint and target API or save the empty search result. Apply
  only a matching migration. The [published assertion hint](https://github.com/apache/netbeans/blob/539b476674e298ce41a588a5f4a743a5c239fe49/java/java.hints/test/unit/src/org/netbeans/modules/java/hints/testing/TinyTest.java#L157-L175)
  keeps the legacy API and provides no migration evidence for these six cases.

## Check the result

The middle column describes the [pinned IDEA inspection's eligibility checks](https://github.com/JetBrains/intellij-community/blob/69f3bd2fc1129de9078ffd2540ab0cd0ef5b9e6e/plugins/junit/core/src/com/intellij/execution/junit/codeInspection/JUnit5ConverterInspection.kt#L25-L61).
A candidate still needs a recorded action, source diff and test run.

| Case | IDEA class inspection at the cited revision | Observable behavior in either IDE |
| --- | --- | --- |
| #1123 | Candidate | Both stubs work with one static mock. Closing it restores the real lookup. |
| #1124 | Excluded by `@Rule` | The typed matcher checks the missing file name. |
| #1125 | Excluded by `@RunWith` | Each row supplies constructor data before its single setup call. |
| #1126 | Excluded by `@RunWith` | The inherited factory supplies both rows, 8 and 13. |
| #1167 | Control is a candidate. The custom rule excludes its owner. | Record the two classes separately. The rule must open and close around the test. |
| #1207 | Candidate | Initialization precedes configuration in this fixture. [JUnit 4](https://junit.org/junit4/javadoc/4.13/org/junit/Before.html) gives no general order within a class. |

Save all files. Repeat the identical Maven command and retain its exit status,
log, diff and fresh XML alongside the baseline. Compare invocation names, counts
and states. Record any explicit name mappings. Distinguish migrated classes,
unchanged Vintage tests, no action offered and failures. Keep manual repairs in
a separate trial. A missing IDE or unresolved dependencies mean **unmeasured**.

For headless checks, [IDEA's inspector](https://www.jetbrains.com/help/idea/command-line-code-inspector.html)
exports findings. [NetBeans Jackpot](https://netbeans.apache.org/front/main/jackpot/)
can apply a specified hint. An inspection report alone establishes no rewrite,
and a custom hint needs a separately labelled trial.
