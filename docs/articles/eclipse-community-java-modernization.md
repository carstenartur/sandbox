# Beyond Quick Fixes: What Does This Java Code Actually Need?

A reviewer asks, “Could this variable be a `Collection`?” Changing the declaration takes seconds. Answering the question can take a trip through an entire method. Somewhere below the fold there might be a single `get(0)`.

[Sandbox](https://github.com/carstenartur/sandbox) is an independent, experimental EPL-2.0 project built on Eclipse JDT. Three of its cleanups put the compiler’s knowledge to work on everyday review questions. How much of a class does this code use? Can I turn a stream back into a loop without changing which methods it calls? And what would it take to see a state name in the debugger where I see an integer today?

[Sandbox 1.3.12](https://github.com/carstenartur/sandbox/releases/tag/v1.3.12) targets Eclipse 2026-12 with Java 25. In a development installation, use **Help → Install New Software…** with `https://carstenartur.github.io/sandbox/releases/1.3.12/`. For the opening examples select Use General Type, JavaHelper View, Functional Converter and Int to Enum. The other exercises use the JUnit cleanup and TriggerPattern.

## How far up the hierarchy can we go?

```java
ArrayList<String> names = new ArrayList<>();
names.add("Ada");
```

Imagine the declaration at the top of a long method. Here are three versions of that method, each starting with those same lines.

| What else happens to `names`? | Least specific of these three types that compiles |
| --- | --- |
| Nothing else | `Collection<String>` |
| A later statement reads `names.get(0)` | `List<String>` |
| A later statement calls `names.ensureCapacity(8)` | `ArrayList<String>` |

In all three versions the object remains an `ArrayList`. What changes is the promise the declaration makes to the reader. With `Collection`, someone adding an indexed lookup will have to reconsider that promise.

Enable **Use General Type (Sandbox)** in a Clean Up profile. JDT can tell which occurrences of `names` refer to this declaration, even when a field has the same spelling. The [analyzer](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_common/src/org/sandbox/jdt/internal/corext/util/TypeWideningAnalyzer.java#L512-L594) checks superclass and interface candidates against the members used, including accessibility and checked exceptions. That saves the reviewer the job of finding and checking each use by hand.

![Eclipse compares Names.java. The declaration changes to List and the ArrayList constructor and indexed lookup remain.][names]

*Figure 1. The call to `get(0)` explains why the preview stops at `List`. Eclipse adds its import and keeps `ArrayList` for the constructor. [Full-size preview][names]*

Figures 1 and 2 come from a [native Eclipse workbench run](https://github.com/carstenartur/sandbox/actions/runs/50581647524/job/156075908206) of the 1.3.13 development build on Java 25. For each file the test inspected the preview, applied it and checked that Undo restored the original source.

The table compares Java types. What appears in the preview depends on the starting declaration and the project's Java level. Two separate [Java 8 regression cases](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_use_general_type_test/src/org/eclipse/jdt/ui/tests/quickfix/UseGeneralTypeCleanUpTest.java#L72-L104) show `ArrayList` becoming `List` for `add` and `size`, and [`List` becoming `Collection`](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_use_general_type_test/src/org/eclipse/jdt/ui/tests/quickfix/UseGeneralTypeCleanUpTest.java#L426-L459) for `add` alone. Several interfaces may fit. The reviewer still decides whether order matters to the domain.

Try adding `process(names)`. Even if the method accepts a collection, changing the declared type could select another overload. The [cleanup](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_use_general_type/README.md) leaves such argument uses alone. It works on explicit local declarations and leaves fields, parameters and `var` alone.

### When the same name means two things

In one method, `timeout` is an `int` read from a configuration file in milliseconds. In another it is a `Duration`. Both declarations are legal. A developer copying a calculation between them has to recover the unit before making sense of the number.

Install the **JavaHelper View** feature and open **Window → Show View → Other… → Java → JavaHelper View**. Turn on **Link with Selection**, select a package in Project Explorer and enable **Filter Naming Conflicts**. The [filter](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_usage_view/src/org/sandbox/jdt/ui/helper/views/NamingConflictFilter.java) groups declarations by spelling and flags names associated with multiple qualified types. The declarations can be in entirely separate methods.

Double-click a row to open its declaration. The view switches off linking so that opening the editor keeps the results in place. For the integer, try **Rename Variable with Type Suffix…** and edit the suggestion to `timeoutMillis` in the rename workflow. The unit tells the next reader more than `int` does.

Now consider `names` declared as `ArrayList<String>` in one method and `List<String>` in another. Here the name may be right in both places. The **Widest Type** column uses the same analysis as the cleanup. When alternatives are available, right-click the row and inspect **Change Variable Type**. The menu marks the widest candidate and can offer intermediate choices. Treat each conflict as a review question.

Florian Deißenböck and Markus Pizka described a related Eclipse Identifier Dictionary in [*Concise and Consistent Naming* (2005)](https://doi.org/10.1109/WPC.2005.14). Their plug-in already flagged identical names with different types. What makes the Sandbox view useful here is the choice it puts alongside each finding. Does the concept need a clearer name, or could the code use a common interface?

## Put a breakpoint in a stream

Suppose you want to stop just after a string has been trimmed. You could split the pipeline by hand. In Eclipse, place the caret in the pipeline, press **Ctrl+1** and look for **Enhanced for** or **Iterator while**.

```java
List<String> items = Arrays.asList(" a ", "bb");
List<String> result = new ArrayList<>();
items.stream().map(String::trim).map(String::length)
    .forEach(n -> result.add(select(n)));
```

To see the side-by-side diff, open **Source → Clean Up…** with **Functional Converter (Sandbox)** enabled. Choose **Enhanced for-loop** as the target and enable conversion from stream expressions. The screenshot uses a small variant that prints the selected overload directly.

![Eclipse compares Lengths.java. A stream with two map calls becomes a loop with two typed functions and an Integer passed to select.][lengths]

*Figure 2. Follow `mapped1` on the right. It carries an `Integer` into `select`. The two functions above the loop hold the original `String::trim` and `String::length` references. [Full-size preview][lengths]*

Here is a compact hand-written equivalent of the enhanced loop. Which line would you be tempted to simplify?

```java
for (String item : items) {
    String trimmed = item.trim();
    Integer n = trimmed.length();
    result.add(select(n));
}
```

`String.length()` returns an `int`. Why keep `Integer`? Look at the two overloads in the [original test](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter_test/src/org/sandbox/jdt/ui/tests/quickfix/StreamChainToLoopTest.java#L329-L337).

```java
static String select(Integer n) { return "boxed:" + n; }
static String select(int n)     { return "primitive:" + n; }
```

The second `map` produces a `Stream<Integer>`. On Java 25 the pipeline and both equivalent loop forms produced `[boxed:1, boxed:2]`. Changing just the local declaration to `int` still compiled and produced **`[primitive:1, primitive:2]`**. A check that only counted the two results would pass.

### Pick the form that suits the task

The [loop converter](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter/README.md) separates the traversal from the syntax used to express it. A shared model records the source, operations such as `filter` and `map`, and the terminal action. JDT supplies the types and scopes needed to write them back. In **Functional Converter (Sandbox)** you can choose the target and enable the source forms to consider across a selection.

| Target | Examples of eligible inputs |
| --- | --- |
| Stream | Enhanced loops, iterator loops and some integer index loops |
| Enhanced for | Iterator loops and sequential collection pipelines ending in `forEach` or `forEachOrdered` |
| Iterator while | Enhanced loops over an `Iterable`, sequential pipelines and sources such as `IntStream.rangeClosed` |

A call to `it.next()` advances the iterator. To decide whether it can hide that iterator, Sandbox tracks the declaration behind each reference, including uses after the loop and inside lambdas. In one regression, each pass through `while (it.hasNext())` takes an integer and appends its string representation to an `ArrayList` if it is positive. Select **Stream** and the result is a `filter`, a `map` and `collect(Collectors.toCollection(ArrayList::new))`. The caller still gets a mutable list. Introduce a second `next()` or an `it.remove()` and the cleanup leaves the loop in place. [Conversion example](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter_test/src/org/sandbox/jdt/ui/tests/quickfix/IteratorLoopToStreamTest.java#L455-L494) · [Iterator checks](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter_test/src/org/sandbox/jdt/ui/tests/quickfix/StreamCoverageTest.java#L291-L302)

In the other direction, try `IntStream.rangeClosed(Integer.MAX_VALUE - 1, Integer.MAX_VALUE)`. A hand-written `for (int i = start; i <= end; i++)` would wrap around and keep going after the last value. With **Iterator while**, Sandbox traverses the original range with its JDK iterator. The regression runs both versions and compares the values seen by `peek` and `forEachOrdered`. [Range and runtime checks](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter_test/src/org/sandbox/jdt/ui/tests/quickfix/StreamCoverageTest.java#L71-L113)

IntelliJ IDEA, Apache NetBeans and jSparrow also turn iterator-controlled `while` loops into enhanced `for` loops. We ran three of NetBeans’ own examples through Sandbox in Eclipse. For a typed `Iterator<String>`, Sandbox produced NetBeans’ expected Java file byte for byte. Both kept a loop that removes elements through its iterator. In a subclass of `ArrayList<String>` that holds its own iterator in a raw `Iterator` variable, NetBeans produces `for (String s : this)`. Sandbox keeps the `while`. [The three inputs and their results](../qa/eclipse-community-java-modernization.md#three-identical-netbeans-inputs)

IDEA also converts some `readLine()` loops to streams. In the other direction, its `Stream.generate` example uses a labelled `while (true)` around a counted `for` to enforce `limit(33)`. Sandbox skips stateful stages such as `limit` and parallel streams in that direction. Its distinctive choice is visible on the collection pipeline in Figure 2. For that same input, select **Enhanced for** to step through the elements or **Iterator while** to inspect the iterator itself. [IDEA’s generated loop](https://github.com/JetBrains/intellij-community/blob/69f3bd2fc1129de9078ffd2540ab0cd0ef5b9e6e/java/java-tests/testData/codeInsight/daemonCodeAnalyzer/quickFix/streamToLoop/afterGenerate.java#L12-L24) · [Comparative examples and settings](../qa/eclipse-community-java-modernization.md#which-while-loops-can-each-tool-convert)

The [pipeline test](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter_test/src/org/sandbox/jdt/ui/tests/quickfix/StreamChainToLoopTest.java#L425-L435) requires an actual rewrite, runs the original and converted code, compares results and applies the cleanup again. That second pass must leave the converted source unchanged. It catches a different problem from the overload check — a cleanup that keeps editing its own output.

## Give an integer state a name in the debugger

When the debugger shows `9` for `IJavaElement.getElementType()`, JDT Core is telling you that the element is a method. Eclipse 2.1 already assigned `9` to `IJavaElement.METHOD` in 2003, before Java gained enums in 5.0. The interface grew from 13 element kinds to 17 by Eclipse 4.42. All 13 original numbers still mean the same thing. [JDT Core then](https://github.com/eclipse-jdt/eclipse.jdt.core/blob/63b3ac3c27336eb4db89f37ff9b2e409a2c25c5c/org.eclipse.jdt.core/model/org/eclipse/jdt/core/IJavaElement.java#L37-L111) · [JDT Core now](https://github.com/eclipse-jdt/eclipse.jdt.core/blob/dd2c87485ce2f01b4fc88167f1db701dd6540b35/org.eclipse.jdt.core/model/org/eclipse/jdt/core/IJavaElement.java#L40-L145) · [Java enum types](https://docs.oracle.com/javase/8/docs/technotes/guides/language/enums.html)

JDT UI shows why those numbers can outlive an implementation. The Type Hierarchy view saves `0` for supertypes, `1` for subtypes and `2` for the classic hierarchy. The current API declares the classic mode first. If you wrote `enum Mode { CLASSIC, SUPERTYPES, SUBTYPES }` and restored a saved `2` with `Mode.values()[2]`, the user would reopen the view in subtype mode. [Mode values](https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/8494eae205031a837f182340942b7bdf1367ec51/org.eclipse.jdt.ui/ui/org/eclipse/jdt/ui/ITypeHierarchyViewPart.java#L61-L77) · [Saved workbench state](https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/8494eae205031a837f182340942b7bdf1367ec51/org.eclipse.jdt.ui/ui/org/eclipse/jdt/internal/ui/typehierarchy/TypeHierarchyViewPart.java#L1610-L1615)

A private state is easier to change. Enable **Convert state constants to enum** on the **Int to Enum (Sandbox)** cleanup tab. Sandbox checks for distinct integral or string constants, follows uses of the state parameter and requires every caller to supply a known constant. In one regression, `process(STATUS_REJECTED)` becomes `process(Status.REJECTED)` and the parameter changes from `int` to `Status`. At the same breakpoint on Java 25, the two calls carried `0` and `2` before the change, then enum values named `PENDING` and `REJECTED` afterwards. Both runs printed the same messages. [Source and debugger replay](../qa/eclipse-community-java-modernization.md#constant-to-enum-in-jdt-and-in-the-debugger)

![Eclipse Clean Up lists StateOwner.java and StateCaller.java under one checkbox. The comparison replaces two integer constants with enum Status and changes the parameter type.][enum-preview]

*Figure 3. This two-state example changes the parameter in StateOwner.java and its caller in StateCaller.java. The patched JDT UI shows both files under one checkbox. In stock Eclipse, enable project-wide analysis and select the whole Java project to include the callers. [Full-size preview][enum-preview]*

A private lookup table can still use `labels[state.ordinal()]` when the original integer values match the enum positions and the table is confined to local reads. An existing public API needs a different guarantee. For eligible public final classes, a separate opt-in adds a typed entry point such as `processValue(Status)` that calls the existing `process(int)`. Its enum exposes the original number through `legacyValue()`. An already compiled client can keep calling the same method. [Lookup-table regression](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_int_to_enum_test/src/org/eclipse/jdt/ui/tests/quickfix/Java22/ConstantToEnumTypeTest.java#L140-L175) · [Old-client test](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_int_to_enum_test/src/org/eclipse/jdt/ui/tests/quickfix/Java22/PublicEnumAdapterTest.java#L146-L189)

## Find a method after it has disappeared

Suppose an old bug report mentions `timeoutMillis()`. Searching the current checkout finds a comment saying the method was retired. Which version still had the declaration?

Install **Extra Search**, start its separate Sandbox Git server and open **Window → Show View → Other… → Git Database Index → Git Database Search**. Use **Import Repository…** to send the committed branches and tags of a local repository to that server. Choose **Symbols** and search for `timeoutMillis`. You can start with just the name. [Setup and search modes](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_extra_search/README.md#git-history-and-java-source-search)

We tried this on the 1.3.13 development server with three commits. A introduced the method, B changed only the README and C replaced the method with the comment.

| Question | Result |
| --- | --- |
| Which stored Java source declared `timeoutMillis`? | **Symbols** returned the file at A once. The method existed at both A and B in identical Java source. |
| In which commits was `Clock.java` present at this path? | **Git File History** returned C, B and A, with two distinct file contents. |
| Which commits added or removed a line mentioning the name? | `git log -GtimeoutMillis` matched A and C. |
| What changed in the Java declaration between A and C? | The server’s API diff listed `timeoutMillis` among the methods before the change and an empty method list afterwards. |

Sourcegraph can search commit diffs and look up declarations at a specified revision. CodeShovel follows a known Java method through renames and moves. Sandbox lets the developer start with a declaration name across imported history, then use its path to look at the individual snapshots in Eclipse. A rename starts a separate path history. [Sourcegraph query guide](https://sourcegraph.com/docs/code-search/queries) · [CodeShovel](https://github.com/ataraxie/codeshovel) · [Three-commit replay](../qa/eclipse-community-java-modernization.md#replay-a-historical-declaration-search)

## When the unit of change grows

One of the most useful results of migrating Eclipse's own tests from JUnit 4 to JUnit Jupiter was a file that **didn't change**.

In a [rehearsal ahead of Sandbox 1.3.12](https://github.com/carstenartur/sandbox/actions/runs/49415024009), a cleanup changed 115 Java files and one bundle manifest in `org.eclipse.jdt.ui.tests`. It also found a parameterized test in `ConvertLoopOperationTest.java`. The cleanup couldn't establish that the entire test hierarchy was available to edit, so it reported `PARAMETERIZED_HIERARCHY_OUTSIDE_SCOPE` and left the file byte-for-byte intact. A maintainer can inspect the hierarchy before widening the selection.

How small can a useful migration be? In one JDT test a reviewer can check two imports. In another, the smallest change includes a bundle manifest. The difference comes down to what the test shares with its neighbours.

### Start with two imports

The rehearsal used a [fixed revision of Eclipse JDT UI](https://github.com/eclipse-jdt/eclipse.jdt.ui/tree/c922f757b27b7e2b6215db383cec5f8aafd13227) from the `R4_40` release. In `StringsTest.java`, the entire migration fits in two lines. The imports for `@Test` and `assertEquals` move to Jupiter. The calls inside `removeTrailingCharacters()` stay exactly as they were.

![Eclipse Clean Up compares StringsTest.java side by side. Only the imports of assertEquals and Test are highlighted.][strings]

*Figure 4. The two-argument assertions need no edits. The same test method passed before and after migration. [Full-size preview][strings]*

Now add a failure message. JUnit 4 takes it first and Jupiter takes it last. Here is the change from a [Sandbox regression test](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_junit_cleanup_test/src/org/eclipse/jdt/ui/tests/quickfix/Java8/MigrationAssertionsTest.java#L57-L92):

```diff
- Assert.assertEquals("Values should match", 42, 42);
+ Assertions.assertEquals(42, 42, "Values should match");
```

With three strings, getting this wrong can still compile. Consider `assertEquals("currency", "EUR", code)` where `code` is a `String`. Change only the static import and Jupiter compares `"currency"` with `"EUR"`, using the actual currency code as the failure message. That's why the cleanup checks which overload JDT resolved rather than counting arguments.

### What would another tool change?

We gave the same input to Sandbox that OpenRewrite uses in its published ten-call assertion test. The complete Java output matched OpenRewrite's expected file byte for byte. On IntelliJ IDEA's three-string input the two rewrites agree on the argument order. Sandbox uses a static import and IDEA's expected diff qualifies the call with `Assertions`. Apache NetBeans publishes a hint for a different repair. Given a legacy assertion with the actual value first, it puts the expected value back in its slot and keeps the JUnit API in use. [OpenRewrite recipe test][rewrite-assert] · [IntelliJ quick-fix test][idea-assert] · [NetBeans hint test][nb-assert]

For a comparison you can repeat in your own IDE, set `code` to `"EUR"`, then to `"USD"`, and include an unrelated three-string method also named `assertEquals`. We applied the Sandbox cleanup to this fixture in Eclipse. EUR passed. USD failed with the message `currency`, expected value `EUR` and actual value `USD`. The unrelated call kept its original arguments. The [fixture and comparison notes](../qa/eclipse-community-java-modernization.md#comparing-the-same-assertion) distinguish this execution from the vendors' published expectations.

### One checkbox, four files

Two other JDT test classes share `JUnitWorkspaceTestSetup`, a JUnit 4 rule that prepares the workspace and cleans up afterwards. Replacing `@Rule` with `@RegisterExtension` in either test would leave Jupiter trying to use an object that still implements the old lifecycle.

The migration changes the fixture from an `ExternalResource` to a Jupiter extension with `BeforeEachCallback` and `AfterEachCallback`. Both test classes register it. They also gain `@Isolated` to prevent other tests from running in parallel with them. That annotation introduces a new dependency: the Eclipse plug-in's `META-INF/MANIFEST.MF` must import `org.junit.jupiter.api.parallel`. That's the fourth file.

![The selected JUnitWorkspaceTestSetup change lists the fixture, two consumers and the manifest. The diff shows @Rule becoming @RegisterExtension.][fixture]

*Figure 5. Why does the wizard say five files? The unchecked superclass is a separate proposal. The checked change applies all four listed files together. [Full-size preview][fixture]*

This grouping uses an [experimental patched JDT UI](https://github.com/carstenartur/sandbox/blob/v1.3.12/docs/patched-jdt-ui-delivery.md), **not** the standard Eclipse installation. The workbench test applied the four files, checked the compiler diagnostics and used **Undo** to restore the original bytes. On stock Eclipse, don't assume the preview prevents you from deselecting a required edit.

### Check which tests ran

Imagine a parameterized test losing one invocation while another test runs twice. The total stays the same. Even two successful builds would miss the difference.

For the [project-wide rehearsal](https://github.com/carstenartur/sandbox/blob/v1.3.12/qa/upstream-jdt/README.md#junit-4-to-jupiter-on-pinned-jdt-ui), the same Maven build ran before and after the strict cleanup. Both JUnit XML reports said 3,597 tests in their summary headers. Counting the individual `<testcase>` elements told a different story: **3,975 entries in each report, with 3,964 passes, 11 skips and no failures or errors**.

Those are reported occurrences, not distinct test methods. The comparison matched entries by class, test name and outcome, counting repetitions. It found no unexpected additions or omissions. All twelve tests in the two classes sharing the workspace fixture passed in both runs.

The results describe one revision and one [cleanup profile](https://github.com/carstenartur/sandbox/blob/v1.3.12/qa/upstream-jdt/junit4-to-jupiter.properties). They don't show that every custom runner can migrate or that every assertion still tests the right thing. If you run the remaining JUnit 3 or 4 tests on the JUnit Platform, keep the Vintage engine available. Check the [migration boundaries](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_junit_cleanup/MIGRATION_CAPABILITIES.md) before expanding the selection.

### A three-file migration with the released CLI

A [separate pilot](https://github.com/carstenartur/eclipse.jdt.ui/commit/dd4b6b3252dbb964a762cca4b45452304a50120a) used Sandbox 1.3.12 on a later JDT UI revision. The first attempt to import the whole PDE project lacked a complete test target. For patch generation, the pilot isolated three unchanged sources with the original project settings and real dependencies. They shared no rules or runners, and the existing Platform suite and manifest already supported Jupiter.

With **Test** and **Assert** enabled, **Best effort** off and `--batch-max-files 3`, check and apply produced identical patches. All eight edits replaced imports. The [native build](https://github.com/carstenartur/eclipse.jdt.ui/actions/runs/49615756003) then tested the change in JDT UI.

| Class | Imports replaced | Passed before | Passed after |
| --- | ---: | ---: | ---: |
| StringsTest | 2 | 1 | 1 |
| IndentManipulationTest | 3 | 2 | 2 |
| CodeFormatterMigrationTest | 3 | 3 | 3 |

All six method names matched. This was one batch on a fork. The numbers are separate from the earlier rehearsal.

**Choose the review boundary by following dependencies.** Three files worked here. The same limit would split the four-file fixture in Figure 5 if enforced blindly. When consumers must move separately, consider keeping the old rule alongside a Jupiter adapter until the last consumer moves. Check compiler diagnostics, compare the test inventories and repeat the cleanup to look for further edits. The large rehearsal leaves that last question open.

### Which part is worth automating?

JDT UI has a runner that answers a project-specific question. When a subclass exercises refactorings for a new Java language level, should it also rerun the tests declared in its parent? At the pilot revision we verified 37 refactoring test classes that use both `@IgnoreInheritedTests` and `CustomBaseRunner`. Examples include `InlineTempTests1d8` and `ExtractTempTests13`. The runner checks where each method was declared. Removing it changes what the test launcher discovers. [Runner and filter][jdt-runner] · [Two real subclasses and the replay](../qa/eclipse-community-java-modernization.md#replay-the-inherited-test-policy)

Sandbox already ships this behavior for Jupiter in a separate test dependency, `sandbox-junit-migration-support`. Its `PostDiscoveryFilter` removes inherited methods from discovery for classes marked with `@org.sandbox.junit.jupiter.IgnoreInheritedTests`. In a staged migration of a parent and two subclasses, we moved just the marked child to Jupiter. Without the filter, Vintage also ran its inherited method and all four invocations passed. With the released JAR and marker, the launcher found exactly the original three, one on Jupiter and two on Vintage. This makes the next class a reviewable change in its own right. [Support JAR and PDE registration][junit-bridge]

What about `ConvertLoopOperationTest`, the class the cleanup left alone? It inherits from a production loop converter, yet its only test calls a public static method. We kept the 31 pairs of inputs and expected names and passed them to one Jupiter `@ParameterizedTest` via `@MethodSource("data")`. That let us remove the superclass, runner and two injected fields. The [one-file patch](../qa/fixtures/jdt-ui/convert-loop-operation-jupiter.patch) adds eight lines and removes 23. Selecting the class explicitly gave 31 passes on Vintage and 31 on Jupiter. Neither inventory from the earlier project rehearsal contained this class. Jupiter gives the rows different display names, which matters if a build selects tests by name. [Reproduce the direct port](../qa/eclipse-community-java-modernization.md#direct-port-of-the-parameterized-loop-test)

Moving the message in an assertion pays off across unrelated projects. A fixture that owns an Eclipse workspace can often be ported once where it lives. JDT's maintainers did that for `JUnitProjectTestSetup`, moving project creation and deletion into Jupiter callbacks. For a more involved fixture, the maintainer can test who owns a nested project and who restores the previous auto-build setting. A second project with the same contract would be a reason to consider a reusable rewrite. [JDT UI PR #2138](https://github.com/eclipse-jdt/eclipse.jdt.ui/pull/2138) · [JDT fixture and migration evidence](../qa/eclipse-community-java-modernization.md#replay-the-inherited-test-policy)

## Turn a review comment into a project rule

A reviewer asks for `StandardCharsets.UTF_8` wherever a Java string is encoded as UTF-8. In `Export.java`, change `text.getBytes("UTF-8")` to `text.getBytes(java.nio.charset.StandardCharsets.UTF_8)` and leave the edit unsaved. Choose **Sandbox TriggerPattern → Generalize this change…**. The wizard shows the changed return statement. Narrow both fields to the call, select `text` in **Choose variables to generalize…**, then add a guard for the receiver type. The resulting `.sandbox-hint` rule keeps the original charset literal.

```text
<!binding-policy: required>

$text.getBytes("UTF-8")
:: $text instanceof java.lang.String && sourceVersionGE(7)
=> $text.getBytes(java.nio.charset.StandardCharsets.UTF_8)
;;
```

The same placeholder carries the receiver into the replacement. The literal keeps the rule specific to UTF-8. The type guard excludes a device API that happens to call its own method `getBytes`. The source-level guard checks that `StandardCharsets` is available.

![The Sandbox Hint File wizard validates a getBytes draft and offers to try it on a Java project.][wizard]

*Figure 6. The wizard shows the first draft with the Java 7 guard. Add the receiver guard above before choosing **Try on my code…**. [Full-size wizard][wizard]*

The Eclipse preview selected two of the three files. Both `Export.java` and `Label.java` acquired the import, used the `Charset` overload and lost their redundant `throws UnsupportedEncodingException`. In `Other.java` the Latin-1 call and the device method stayed intact, even though the device also offered a `Charset` overload. We compiled and ran the original and the applied sources. For `é`, both UTF-8 paths produced `C3 A9`, Latin-1 produced `E9`, and the device still returned `2A`. A second preview was empty. Undo restored all three sources. The replay used Eclipse's rule-authoring and project-refactoring APIs. [Reproduce the project trial](../qa/eclipse-community-java-modernization.md#triggerpattern-replay)

Once reviewed, save the [`.sandbox-hint` file](https://github.com/carstenartur/sandbox/blob/v1.3.12/docs/triggerpattern-change-to-rule.md) in the project. Removing a checked exception can also affect callers in files where the rule never matched.

### When a rule breaks another file

A [two-file TriggerPattern regression](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_triggerpattern_test/src/org/sandbox/jdt/internal/ui/wizard/ProjectRuleRefactoringTest.java#L154-L192) exercises the opposite direction, decoding bytes. In `Sample.java`, the change to `new String(bytes, StandardCharsets.UTF_8)` lets the cleanup remove `throws UnsupportedEncodingException` from `decode`. Now this code in `Caller.java` fails to compile.

```java
try { return sample.decode(bytes); }
catch (java.io.UnsupportedEncodingException e) { return ""; }
```

The first trial rejects the change and leaves both files intact. The second includes a rule for that particular caller, replacing the whole block with `return sample.decode(bytes);`. The test checks a preview with two edits, applies them and undoes both. The narrow match matters. If another call in the block can still throw the exception, removing the handler would change what happens on failure.

## Try the JUnit cleanup on one test

1. Pick a passing JUnit 4 test in a project that also has the Jupiter API and engine. Record its name and result.
2. Under **Java → Code Style → Clean Up**, edit a profile. On **JUnit Migration (Sandbox)**, enable migration, **Test** and **Assert**. Leave **Best effort** off.
3. Select the file, choose **Source → Clean Up…** and inspect the preview. Apply it, rerun the test and look for the same method and result in the JUnit view. Then try **Undo**.

For team review, the [GitHub Actions workflow](https://github.com/carstenartur/sandbox/blob/v1.3.12/GITHUB_ACTIONS.md) proposes a separate Java diff. It expects Eclipse project metadata and a resolvable classpath. It doesn't import arbitrary Maven or Gradle builds, and its per-file cleanup cannot deliver the coordinated manifest change in Figure 5.

## When fewer operations change the answer

Suppose a file format splits a 64-bit record number into two 32-bit words. Its writer returns the number it stored. Can the mathematics cleanup simplify the return expression even though the method also writes to an array?

```diff
 long high = 17;
 try {
     high = value >>> 32;
     words[0] = (int) high;
     long low = value & 0xffff_ffffL;
     words[1] = (int) low;
-    return (high << 32) + low;
+    return value;
 } catch (RuntimeException e) {
     return high;
 }
```

The unsigned shift extracts the upper word. The mask keeps the lower word nonnegative as a `long`, even when storing it in an `int` gives a negative value. Shifting the upper word back puts the two pieces in disjoint bit positions. Their sum recovers all 64 original bits. The two array stores still matter.

| With `value = 0x0000_0002_8000_0001L` | Return value | Array contents |
| --- | ---: | --- |
| Two slots | 10,737,418,241 | `[2, -2147483647]` |
| One slot | 2 | `[2]` |

In the second row the first store succeeds, the second throws, and the handler returns the upper word. An unconditional `return value` at the start would get both the result and the caller's array wrong. In Eclipse, the Sandbox adapter and Regelsuche 0.5.5 under `PRESERVE_JAVA` changed just the return expression. We compiled the generated source and compared returns and array contents in 30 cases, including negative values and missing or short arrays. The cleanup reported four arithmetic operations before and two after. Wall-clock performance was outside the experiment. [Release regression](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_math_cleanup_test/src/org/sandbox/jdt/math/tests/JavaTaskOptimizationTest.java) · [Profile and reproduction](../qa/eclipse-community-java-modernization.md#reproduce-the-arithmetic-and-encoding-checks)

The numeric type matters too. Regelsuche factored `x*y + x*z` into `x*(y+z)` for three stable Java `int` values. Integer arithmetic wraps modulo 2³², where distributivity still holds. With `double x = Double.MAX_VALUE, y = 2, z = -2`, the first expression adds opposite infinities and yields `NaN`. The second multiplies by zero and yields `0.0`. Replacing the two reads of `x` with calls to `next()` would also change how often Java evaluates the operand.

## A review exercise for your next change

Take one proposed cleanup and change a single line of its input. Add an indexed lookup. Introduce a primitive overload. Give an iterator a second job. If the preview still looks plausible, run both versions and compare the values and side effects. A pair of small examples like that makes an excellent [Sandbox test case](https://github.com/carstenartur/sandbox/issues).

[names]: ../../sandbox_use_general_type_help/images/use-general-type-preview.png
[lengths]: ../../sandbox_functional_converter_help/images/functional-converter-preview.png
[enum-preview]: ../../sandbox_int_to_enum_help/images/int-to-enum-coordinated-preview.png
[strings]: https://raw.githubusercontent.com/carstenartur/sandbox/v1.3.12/sandbox_junit_cleanup_help/images/junit-strings-pinned.png
[fixture]: https://raw.githubusercontent.com/carstenartur/sandbox/v1.3.12/sandbox_junit_cleanup_help/images/junit-workspace-setup-pinned.png
[wizard]: https://raw.githubusercontent.com/carstenartur/sandbox/v1.3.12/sandbox_triggerpattern_help/images/new-hint-rule-wizard.png
[rewrite-assert]: https://github.com/openrewrite/rewrite-testing-frameworks/blob/fe10610d7e8bef903ed657530988fddba99b7b83/src/test/java/org/openrewrite/java/testing/junit5/AssertToAssertionsTest.java#L265-L311
[idea-assert]: https://github.com/JetBrains/intellij-community/blob/69f3bd2fc1129de9078ffd2540ab0cd0ef5b9e6e/plugins/junit/java-tests/test/com/intellij/execution/junit/codeInspection/JavaJUnit5AssertionsConverterInspectionTest.kt#L78-L102
[nb-assert]: https://github.com/apache/netbeans/blob/539b476674e298ce41a588a5f4a743a5c239fe49/java/java.hints/test/unit/src/org/netbeans/modules/java/hints/testing/TinyTest.java#L157-L175
[jdt-runner]: https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/d28b6598b8effd1fe0f7119191b5c26112dc1da2/org.eclipse.jdt.ui.tests.refactoring/test%20cases/org/eclipse/jdt/ui/tests/InheritedTestsFilter.java
[junit-bridge]: https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox-junit-migration-support/README.md
