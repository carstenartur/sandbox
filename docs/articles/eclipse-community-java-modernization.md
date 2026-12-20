# Beyond Quick Fixes: Reproducible Java Modernization with Eclipse JDT and Sandbox

One of the most useful results of migrating Eclipse's own tests from JUnit 4 to JUnit Jupiter was a file that **didn't change**.

In a [rehearsal ahead of Sandbox 1.3.12](https://github.com/carstenartur/sandbox/actions/runs/49415024009), a cleanup changed 115 Java files and one bundle manifest in `org.eclipse.jdt.ui.tests`. It also found a parameterized test in `ConvertLoopOperationTest.java`. The cleanup couldn't establish that the entire test hierarchy was available to edit, so it reported `PARAMETERIZED_HIERARCHY_OUTSIDE_SCOPE` and left the file byte-for-byte intact. A maintainer can inspect the hierarchy before widening the selection.

[Sandbox](https://github.com/carstenartur/sandbox) is an independent, experimental EPL-2.0 project built on Eclipse JDT. It uses the Java compiler's knowledge of which types and methods a program refers to, then presents proposed edits in Eclipse's refactoring preview. The interesting part of a migration is deciding which edits belong together and how to tell whether the same tests still run.

How small can a useful migration be? In one JDT test a reviewer can check two imports. In another, the smallest change includes a bundle manifest. The difference comes down to what the test shares with its neighbours.

## Start with two imports

The rehearsal used a [fixed revision of Eclipse JDT UI](https://github.com/eclipse-jdt/eclipse.jdt.ui/tree/c922f757b27b7e2b6215db383cec5f8aafd13227) from the `R4_40` release. In `StringsTest.java`, the entire migration fits in two lines. The imports for `@Test` and `assertEquals` move to Jupiter. The calls inside `removeTrailingCharacters()` stay exactly as they were.

![Eclipse Clean Up compares StringsTest.java side by side. Only the imports of assertEquals and Test are highlighted.][strings]

*Figure 1. The two-argument assertions need no edits. The same test method passed before and after migration. [Full-size preview][strings]*

Now add a failure message. JUnit 4 takes it first and Jupiter takes it last. Here is the change from a [Sandbox regression test](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_junit_cleanup_test/src/org/eclipse/jdt/ui/tests/quickfix/Java8/MigrationAssertionsTest.java#L57-L92):

```diff
- Assert.assertEquals("Values should match", 42, 42);
+ Assertions.assertEquals(42, 42, "Values should match");
```

With three strings, getting this wrong can still compile. Consider `assertEquals("currency", "EUR", code)` where `code` is a `String`. Change only the static import and Jupiter compares `"currency"` with `"EUR"`, using the actual currency code as the failure message. That's why the cleanup checks which overload JDT resolved rather than counting arguments.

### What would another tool change?

Try the three-string assertion above with `code` set to `"EUR"`, then to `"USD"`. A correct migration passes the first case and fails the second with expected value `EUR`, actual value `USD` and message `currency`. A swapped expected and actual value can survive a check of pass/fail alone.

The [OpenRewrite recipe test](https://github.com/openrewrite/rewrite-testing-frameworks/blob/fe10610d7e8bef903ed657530988fddba99b7b83/src/test/java/org/openrewrite/java/testing/junit5/AssertToAssertionsTest.java#L276-L302) and [IntelliJ IDEA quick-fix test](https://github.com/JetBrains/intellij-community/blob/69f3bd2fc1129de9078ffd2540ab0cd0ef5b9e6e/plugins/junit/java-tests/test/com/intellij/execution/junit/codeInspection/JavaJUnit5AssertionsConverterInspectionTest.kt#L78-L102) both show a three-string message moving to the end. The [Apache NetBeans hint test](https://github.com/apache/netbeans/blob/539b476674e298ce41a588a5f4a743a5c239fe49/java/java.hints/test/unit/src/org/netbeans/modules/java/hints/testing/TinyTest.java#L157-L175) tackles a related mistake. It swaps actual and expected while keeping the message first in the legacy API. These are published test cases for different operations. They leave the shared fixture question open.

## One checkbox, four files

Two other JDT test classes share `JUnitWorkspaceTestSetup`, a JUnit 4 rule that prepares the workspace and cleans up afterwards. Replacing `@Rule` with `@RegisterExtension` in either test would leave Jupiter trying to use an object that still implements the old lifecycle.

The migration changes the fixture from an `ExternalResource` to a Jupiter extension with `BeforeEachCallback` and `AfterEachCallback`. Both test classes register it. They also gain `@Isolated` to prevent other tests from running in parallel with them. That annotation introduces a new dependency: the Eclipse plug-in's `META-INF/MANIFEST.MF` must import `org.junit.jupiter.api.parallel`. That's the fourth file.

![The selected JUnitWorkspaceTestSetup change lists the fixture, two consumers and the manifest. The diff shows @Rule becoming @RegisterExtension.][fixture]

*Figure 2. Why does the wizard say five files? The unchecked superclass is a separate proposal. The checked change applies all four listed files together. [Full-size preview][fixture]*

This grouping uses an [experimental patched JDT UI](https://github.com/carstenartur/sandbox/blob/v1.3.12/docs/patched-jdt-ui-delivery.md), **not** the standard Eclipse installation. The workbench test applied the four files, checked the compiler diagnostics and used **Undo** to restore the original bytes. On stock Eclipse, don't assume the preview prevents you from deselecting a required edit.

## Check which tests ran

Imagine a parameterized test losing one invocation while another test runs twice. The total stays the same. Even two successful builds would miss the difference.

For the [project-wide rehearsal](https://github.com/carstenartur/sandbox/blob/v1.3.12/qa/upstream-jdt/README.md#junit-4-to-jupiter-on-pinned-jdt-ui), the same Maven build ran before and after the strict cleanup. Both JUnit XML reports said 3,597 tests in their summary headers. Counting the individual `<testcase>` elements told a different story: **3,975 entries in each report, with 3,964 passes, 11 skips and no failures or errors**.

Those are reported occurrences, not distinct test methods. The comparison matched entries by class, test name and outcome, counting repetitions. It found no unexpected additions or omissions. All twelve tests in the two classes sharing the workspace fixture passed in both runs.

The results describe one revision and one [cleanup profile](https://github.com/carstenartur/sandbox/blob/v1.3.12/qa/upstream-jdt/junit4-to-jupiter.properties). They don't show that every custom runner can migrate or that every assertion still tests the right thing. If you run the remaining JUnit 3 or 4 tests on the JUnit Platform, keep the Vintage engine available. Check the [migration boundaries](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_junit_cleanup/MIGRATION_CAPABILITIES.md) before expanding the selection.

## A three-file migration with the released CLI

A [separate pilot](https://github.com/carstenartur/eclipse.jdt.ui/commit/dd4b6b3252dbb964a762cca4b45452304a50120a) used Sandbox 1.3.12 on a later JDT UI revision. The first attempt to import the whole PDE project lacked a complete test target. For patch generation, the pilot isolated three unchanged sources with the original project settings and real dependencies. They shared no rules or runners, and the existing Platform suite and manifest already supported Jupiter.

With **Test** and **Assert** enabled, **Best effort** off and `--batch-max-files 3`, check and apply produced identical patches. All eight edits replaced imports. The [native build](https://github.com/carstenartur/eclipse.jdt.ui/actions/runs/49615756003) then tested the change in JDT UI.

| Class | Imports replaced | Passed before | Passed after |
| --- | ---: | ---: | ---: |
| StringsTest | 2 | 1 | 1 |
| IndentManipulationTest | 3 | 2 | 2 |
| CodeFormatterMigrationTest | 3 | 3 | 3 |

All six method names matched. This was one batch on a fork. The numbers are separate from the earlier rehearsal.

**Choose the review boundary by following dependencies.** Three files worked here. The same limit would split the four-file fixture in Figure 2 if enforced blindly. When consumers must move separately, consider keeping the old rule alongside a Jupiter adapter until the last consumer moves. Check compiler diagnostics, compare the test inventories and repeat the cleanup to look for further edits. The large rehearsal leaves that last question open.

## Turn a review comment into a project rule

Suppose the same comment keeps coming up in code review: "Use `StandardCharsets.UTF_8` instead of spelling out the charset name." You want to replace `text.getBytes("UTF-8")`, but certainly not `text.getBytes("ISO-8859-1")`.

Make the first edit in a saved Java file and leave it unsaved. Choose **Sandbox TriggerPattern → Generalize this change…**. In **Choose variables to generalize…**, select `text` and leave the string literal alone. Here the placeholder is called `$s`. You can also enter the draft directly in the **Sandbox Hint File** wizard, without an AI provider:

```text
<!binding-policy: required>

$s.getBytes("UTF-8")
:: sourceVersionGE(7)
=> $s.getBytes(java.nio.charset.StandardCharsets.UTF_8)
;;
```

![The Sandbox Hint File wizard shows the getBytes pattern, Java 7 guard, replacement and a warning that behavior and project use have not been verified.][wizard]

*Figure 3. The wizard has checked the rule's syntax. It hasn't run the rule on a project. [Full-size wizard][wizard]*

`$s` stands for the receiver on both sides. The guard checks the project's source level because `StandardCharsets` arrived in Java 7. It doesn't tell you who owns `getBytes`. Choose **Try on my code…**, select a Java project and check that the method belongs to `java.lang.String`. The trial doesn't install the rule.

Open **Preview** and look beyond the changed line. The `Charset` overload doesn't declare `UnsupportedEncodingException`. If the old call was the only reason for a `catch` block, that block may now be unreachable.

Give the rule a counterexample before sharing it. For the character `é` (U+00E9), the UTF-8 call should still produce the bytes `C3 A9`; the Latin-1 call must stay untouched and produce `E9`. A rule that replaces both calls can compile and still corrupt a file. Once satisfied, finish the wizard and commit the [`.sandbox-hint` file](https://github.com/carstenartur/sandbox/blob/v1.3.12/docs/triggerpattern-change-to-rule.md) with the project so the next contributor can review the same rule.

### When a rule breaks another file

A [two-file TriggerPattern regression](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_triggerpattern_test/src/org/sandbox/jdt/internal/ui/wizard/ProjectRuleRefactoringTest.java#L154-L192) exercises the opposite direction, decoding bytes. In `Sample.java`, the change to `new String(bytes, StandardCharsets.UTF_8)` lets the cleanup remove `throws UnsupportedEncodingException` from `decode`. Now this code in `Caller.java` fails to compile.

```java
try { return sample.decode(bytes); }
catch (java.io.UnsupportedEncodingException e) { return ""; }
```

The first trial rejects the change and leaves both files intact. The second includes a rule for that particular caller, replacing the whole block with `return sample.decode(bytes);`. The test checks a preview with two edits, applies them and undoes both. The narrow match matters. If another call in the block can still throw the exception, removing the handler would change what happens on failure.

## Try it on one test

[Sandbox 1.3.12](https://github.com/carstenartur/sandbox/releases/tag/v1.3.12) targets Eclipse 2026-12 with Java 25. In a development installation, use **Help → Install New Software…** with `https://carstenartur.github.io/sandbox/releases/1.3.12/`. Select the JUnit cleanup and, for the rule exercise, TriggerPattern.

1. Pick a passing JUnit 4 test in a project that also has the Jupiter API and engine. Record its name and result.
2. Under **Java → Code Style → Clean Up**, edit a profile. On **JUnit Migration (Sandbox)**, enable migration, **Test** and **Assert**. Leave **Best effort** off.
3. Select the file, choose **Source → Clean Up…** and inspect the preview. Apply it, rerun the test and look for the same method and result in the JUnit view. Then try **Undo**.

For team review, the [GitHub Actions workflow](https://github.com/carstenartur/sandbox/blob/v1.3.12/GITHUB_ACTIONS.md) proposes a separate Java diff. It expects Eclipse project metadata and a resolvable classpath. It doesn't import arbitrary Maven or Gradle builds, and its per-file cleanup cannot deliver the coordinated manifest change in Figure 2.

## When fewer operations change the answer

For one more example, give [Regelsuche](https://github.com/carstenartur/Regelsuche) three stable Java `int` inputs. In a separate Java 25 experiment, the [pinned optimizer SDK](https://github.com/carstenartur/sandbox/tree/e6ffe16fa879b42fb99bc18d201b994c3d4dc7f2/sandbox_math_cleanup/lib) proposed this change under `PRESERVE_JAVA` and verified the candidate again.

```diff
- return x * y + x * z;
+ return x * (y + z);
```

Java integer overflow wraps modulo 2³², where multiplication still distributes over addition. Both forms agreed on all 343 triples drawn from seven boundary and small values. Now use `double x = Double.MAX_VALUE, y = 2, z = -2;`. The original adds opposite infinities and produces `NaN`. The replacement multiplies by zero and produces `0.0`.

Even for integers, replacing both occurrences of `x` with `next()` changes the question. Factoring would discard a call. The [Sandbox adapter](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_math_cleanup/README.md) has to account for Java evaluation. In a [release regression](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_math_cleanup_test/src/org/sandbox/jdt/math/tests/JavaTaskOptimizationTest.java), it simplifies a value reconstructed from two halves of a `long` back to the original value while retaining both array writes. With a one-element array, the first write must still be visible when the second throws.

## What makes a useful contribution

Sandbox isn't an Eclipse Foundation product, but experiments can make their way upstream. In 2022, Eclipse JDT UI [merged a cleanup contributed by Carsten Hammer and Jeff Johnston](https://github.com/eclipse-jdt/eclipse.jdt.ui/pull/55) to convert eligible `while` loops to enhanced `for` loops. If you contribute a cleanup, bring two small examples: the code it should change and the almost identical code it must leave alone.

[strings]: https://raw.githubusercontent.com/carstenartur/sandbox/v1.3.12/sandbox_junit_cleanup_help/images/junit-strings-pinned.png
[fixture]: https://raw.githubusercontent.com/carstenartur/sandbox/v1.3.12/sandbox_junit_cleanup_help/images/junit-workspace-setup-pinned.png
[wizard]: https://raw.githubusercontent.com/carstenartur/sandbox/v1.3.12/sandbox_triggerpattern_help/images/new-hint-rule-wizard.png
