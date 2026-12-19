# Beyond Quick Fixes: Reproducible Java Modernization with Eclipse JDT and Sandbox

One of the most useful results of migrating Eclipse's own tests from JUnit 4 to JUnit Jupiter was a file that **didn't change**.

In a [rehearsal ahead of Sandbox 1.3.12](https://github.com/carstenartur/sandbox/actions/runs/49415024009), a cleanup changed 115 Java files and one bundle manifest in `org.eclipse.jdt.ui.tests`. It also found a parameterized test in `ConvertLoopOperationTest.java`. The cleanup couldn't establish that the entire test hierarchy was available to edit, so it reported `PARAMETERIZED_HIERARCHY_OUTSIDE_SCOPE` and left the file byte-for-byte intact. The next step was clear: check whether the missing superclass could be included, or leave this test on JUnit 4.

[Sandbox](https://github.com/carstenartur/sandbox) is an independent, experimental EPL-2.0 project built on Eclipse JDT. It uses the Java compiler's knowledge of which types and methods a program refers to, then presents proposed edits in Eclipse's refactoring preview. The interesting part of a migration is deciding which edits belong together and how to tell whether the same tests still run.

## The unit of modernization is not always a file

A search-and-replace operates on text. A compiler-aware cleanup can distinguish declarations that look identical but resolve to different methods. A project-wide migration must go further: it must account for shared fixtures, inheritance, build metadata and the tests that actually execute. These are three different levels of reasoning, and success at one does not imply success at the next.

JUnit migration makes the distinction unusually visible. Changing an assertion can be a local edit; changing a test lifecycle can require a coordinated change across several compilation units. A useful modernization tool therefore needs both a way to propose changes and a way to decline them when the available evidence is insufficient.

## Start with two imports

The rehearsal used a [fixed revision of Eclipse JDT UI](https://github.com/eclipse-jdt/eclipse.jdt.ui/tree/c922f757b27b7e2b6215db383cec5f8aafd13227) from the `R4_40` release. In `StringsTest.java`, the entire migration fits in two lines. The imports for `@Test` and `assertEquals` move to Jupiter. The calls inside `removeTrailingCharacters()` stay exactly as they were.

![Eclipse Clean Up compares StringsTest.java side by side. Only the imports of assertEquals and Test are highlighted.][strings]

*Figure 1. The two-argument assertions need no edits. The same test method passed before and after migration. [Full-size preview][strings]*

Now add a failure message. JUnit 4 takes it first; Jupiter takes it last. Here is the change from a [Sandbox regression test](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_junit_cleanup_test/src/org/eclipse/jdt/ui/tests/quickfix/Java8/MigrationAssertionsTest.java#L57-L92):

```diff
- Assert.assertEquals("Values should match", 42, 42);
+ Assertions.assertEquals(42, 42, "Values should match");
```

With three strings, getting this wrong can still compile. Consider `assertEquals("currency", "EUR", code)` where `code` is a `String`. Change only the static import and Jupiter compares `"currency"` with `"EUR"`, using the actual currency code as the failure message. That's why the cleanup checks which overload JDT resolved rather than counting arguments.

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

## From a large migration to reviewable increments

The rehearsal suggests a practical strategy for maintainers of large Eclipse plug-ins: migrate independent tests first, then tackle shared fixtures and their consumers as groups. Where a fixture has both JUnit 4 and Jupiter consumers, consider introducing a separate Jupiter adapter before removing the legacy rule. This is a proposed migration strategy, not a claim that Sandbox automatically partitions arbitrary projects into pull requests.

A useful review boundary is the smallest set of edits that can compile and execute independently. A limit of ten files, for example, should not split a fixture from its required consumers or manifest changes. Conversely, unrelated tests need not be included just because they use the same annotation.

For each increment, a maintainer can ask four questions:

- **Scope:** Are all declarations and consumers needed by the transformation available?
- **Compilation:** Does the resulting project compile, including its OSGi dependencies?
- **Execution:** Does the before/after test inventory preserve names, outcomes and multiplicities?
- **Repeatability:** Does a second cleanup pass leave the migrated code unchanged, and can the original change be reviewed or reverted?

The rehearsal supplies evidence for the first three questions and the coordinated workbench Undo exercise. A project-wide second-pass idempotence result is not reported here. Nor does an unchanged inventory prove behavioral equivalence: an assertion could become weaker without changing a test's name or outcome. Negative regression cases and human review remain important.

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

## Try it on one test

[Sandbox 1.3.12](https://github.com/carstenartur/sandbox/releases/tag/v1.3.12) targets Eclipse 2026-12 with Java 25. In a development installation, use **Help → Install New Software…** with `https://carstenartur.github.io/sandbox/releases/1.3.12/`. Select the JUnit cleanup and, for the rule exercise, TriggerPattern.

1. Pick a passing JUnit 4 test in a project that also has the Jupiter API and engine. Record its name and result.
2. Under **Java → Code Style → Clean Up**, edit a profile. On **JUnit Migration (Sandbox)**, enable migration, **Test** and **Assert**. Leave **Best effort** off.
3. Select the file, choose **Source → Clean Up…** and inspect the preview. Apply it, rerun the test and look for the same method and result in the JUnit view. Then try **Undo**.

For team review, the [GitHub Actions workflow](https://github.com/carstenartur/sandbox/blob/v1.3.12/GITHUB_ACTIONS.md) proposes a separate Java diff. It expects Eclipse project metadata and a resolvable classpath. It doesn't import arbitrary Maven or Gradle builds, and its per-file cleanup cannot deliver the coordinated manifest change in Figure 2.

## Why mathematical identities need Java semantics

Even a familiar identity can be an invalid source transformation. Consider these three illustrative expressions:

```java
int a = x - x;             // stable local int
double b = d - d;          // d may be infinite or NaN
int c = next() - next();   // two evaluations, potentially different values
```

For a stable local integer, subtraction from itself yields zero. For floating-point infinity, subtraction from itself yields NaN. For a method call, removing evaluations can change observable behavior. A mathematical identity is therefore only one part of a Java rewrite's justification; the other part is the language-specific applicability condition.

This is where a symbolic reasoning component such as Regelsuche and a compiler-aware host such as JDT have complementary roles. The examples explain the design problem rather than claiming that this exact set of expressions was executed in the release rehearsal. See the [mathematics cleanup documentation](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_math_cleanup/README.md) for the implemented scope.

## What makes a useful contribution

The best counterexamples often look trivial. In arithmetic, `x - x` is zero. In Java, `next() - next()` makes two calls that may return different values. That's the distinction behind the optional [mathematics cleanup](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_math_cleanup/README.md): Sandbox checks Java types and evaluation order; Regelsuche checks the arithmetic. Mathematical assumptions require explicit opt-in. A lower operation count is not a JVM benchmark.

Sandbox isn't an Eclipse Foundation product, but experiments can make their way upstream. In 2022, Eclipse JDT UI [merged a cleanup contributed by Carsten Hammer and Jeff Johnston](https://github.com/eclipse-jdt/eclipse.jdt.ui/pull/55) to convert eligible `while` loops to enhanced `for` loops. If you contribute a cleanup, bring two small examples: the code it should change and the almost identical code it must leave alone.

[strings]: https://raw.githubusercontent.com/carstenartur/sandbox/v1.3.12/sandbox_junit_cleanup_help/images/junit-strings-pinned.png
[fixture]: https://raw.githubusercontent.com/carstenartur/sandbox/v1.3.12/sandbox_junit_cleanup_help/images/junit-workspace-setup-pinned.png
[wizard]: https://raw.githubusercontent.com/carstenartur/sandbox/v1.3.12/sandbox_triggerpattern_help/images/new-hint-rule-wizard.png
