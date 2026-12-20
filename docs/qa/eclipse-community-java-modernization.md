# Editorial QA: Beyond Quick Fixes

[Article](../articles/eclipse-community-java-modernization.md) · Evidence reviewed 19–20 December 2026

The checks cover the published release, archived CI reports, native workbench captures and the independent Java and Git replays below. Each replay identifies the version it used.

## Release and attribution

- [Sandbox 1.3.12](https://github.com/carstenartur/sandbox/releases/tag/v1.3.12) resolves to `55729e775c58bf67d32bfdcd73fcfb1f24ac7277`. The [release record](https://github.com/carstenartur/sandbox/releases/download/v1.3.12/release-evidence.json) names the versioned p2 site. The [distribution report](https://github.com/carstenartur/sandbox/releases/download/v1.3.12/verification.json) lists the JUnit, TriggerPattern and mathematics features at 1.3.12 on Eclipse 2026-12, Linux GTK x86_64. The [published p2 directory](https://github.com/carstenartur/sandbox/tree/gh-pages/releases/1.3.12) contains the repository metadata and a matching verification report.
- The [patched JDT UI host](https://github.com/carstenartur/sandbox/blob/v1.3.12/docs/patched-jdt-ui-delivery.md) in Figures 3 and 5 is separate from the standard installation. The [cleanup review action](https://github.com/carstenartur/sandbox/blob/v1.3.12/GITHUB_ACTIONS.md) proposes Java-only edits, not the four-file operation.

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

The three original full-size PNGs for the JUnit and rule-authoring examples (Figures 4–6) were visually inspected. Their release URLs returned `image/png` and their SHA-256 digests matched the repository and the respective CI artifacts. GitHub's Markdown renderer resolved the three images, alt text and full-size links. Figures 1 and 2 have separate native captures. Figure 3 reuses the released Int to Enum image.

| Figure | What the evidence establishes |
| --- | --- |
| [3. Constant to Enum](../../sandbox_int_to_enum_help/images/int-to-enum-coordinated-preview.png) | The release image shows one candidate, two source files and the change from `int` to `Status`. The [patched-host workbench run](https://github.com/carstenartur/sandbox/actions/runs/50585714134/job/156088393717) exercised the same scenario. See [capture details](#constant-to-enum-in-jdt-and-in-the-debugger). |
| [4. StringsTest](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_junit_cleanup_help/images/junit-strings-pinned.provenance.json) | [Native preview run](https://github.com/carstenartur/sandbox/actions/runs/49415024009/job/152129030002): `PinnedJUnitPreviewSWTBotTest` passed. The two import edits match the tested patch. `removeTrailingCharacters` passed in both XML reports. The message-order example is a separate regression. |
| [5. Shared fixture](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_junit_cleanup_help/images/junit-workspace-setup-pinned.provenance.json) | `PinnedCoordinatedJUnitPreviewSWTBotTest` passed in the same job. Three Java sources and one manifest were selected; the superclass was not. The test checks Apply, diagnostics, Undo and exclusion. The two consumers had seven and five passing cases in each phase. |
| [6. Rule authoring](https://raw.githubusercontent.com/carstenartur/sandbox/v1.3.12/sandbox_triggerpattern_help/images/new-hint-rule-wizard.png) | [Help run, 15 December, attempt 2](https://github.com/carstenartur/sandbox/actions/runs/49431313089/job/152275183355) ran `captureNewHintRuleWizard`. The screenshot shows manual entry and language validation, not a successful project trial. |

The [15 December Maven reports](https://github.com/carstenartur/sandbox/actions/runs/49472630819) show no failures, errors or skips in `MigrationAssertionsTest` (11), `NewRuleWizardPageTest` (19), `ProjectRulePreviewTest` (1) and `ProjectRuleRefactoringTest` (39). These cover message ordering, authoring, cancellation, stale previews, compiler errors and Undo. The charset caller regression uses a `String` constructor, not the article's `getBytes` draft.

## Independent checks on 20 December 2026

### Declaration types and loop conversion

The opening table compares three declaration choices under Temurin 25.0.5. Compile each variant separately with `javac -Xlint:all -Werror Names.java`. Replace TYPE with ArrayList, List or Collection and USE with each statement group below.

```java
import java.util.*;
class Names {
    void run() {
        TYPE<String> names = new ArrayList<>();
        USE
    }
}
```

| USE | ArrayList | List | Collection |
| --- | --- | --- | --- |
| `names.add("Ada");` | OK | OK | OK |
| `names.add("Ada"); names.get(0);` | OK | OK | Missing get |
| `names.ensureCapacity(8);` | OK | Missing ensureCapacity | Missing ensureCapacity |

Six compiled and three failed as expected. The last row isolates the capacity call. The [Java 8 cleanup fixtures](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_use_general_type_test/src/org/eclipse/jdt/ui/tests/quickfix/UseGeneralTypeCleanUpTest.java) document distinct starting declarations. The [selection code](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_common/src/org/sandbox/jdt/internal/corext/util/TypeWideningAnalyzer.java#L512-L540) recurses through eligible superclasses and considers direct interfaces. A later eligible interface can replace a previous candidate. There is no guarantee of a globally unique least specific type.

The [pipeline fixtures](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter_test/src/org/sandbox/jdt/ui/tests/quickfix/StreamChainToLoopTest.java#L254-L435) pair 15 input bodies with two targets. This is a source count. The following independent Java check uses hand-written equivalents and a negative control. Run `javac -Xlint:all -Werror ReviewExamples.java` and `java ReviewExamples`. Observed output was `[boxed:1, boxed:2] / [primitive:1, primitive:2]`. The native previews below are a separate workbench exercise.

```java
import java.util.*;

class ReviewExamples {
    static String select(Integer n) { return "boxed:" + n; }
    static String select(int n) { return "primitive:" + n; }

    public static void main(String[] args) {
        List<String> items = Arrays.asList(" a ", "bb");
        List<String> stream = new ArrayList<>();
        items.stream().map(String::trim).map(String::length)
            .forEach(n -> stream.add(select(n)));

        List<String> loop = new ArrayList<>();
        for (String item : items) {
            String trimmed = item.trim();
            Integer n = trimmed.length();
            loop.add(select(n));
        }

        List<String> iterator = new ArrayList<>();
        Iterator<String> it = items.iterator();
        while (it.hasNext()) {
            Integer n = it.next().trim().length();
            iterator.add(select(n));
        }

        List<String> control = new ArrayList<>();
        for (String item : items) {
            int n = item.trim().length();
            control.add(select(n));
        }
        if (!stream.equals(Arrays.asList("boxed:1", "boxed:2"))
                || !stream.equals(loop) || !stream.equals(iterator)
                || !control.equals(Arrays.asList("primitive:1", "primitive:2")))
            throw new AssertionError();
        System.out.println(stream + " / " + control);
    }
}
```

### Native Eclipse captures for Figures 1 and 2

The [20 December generation job](https://github.com/carstenartur/sandbox/actions/runs/50581647524/job/156075908206) on `c352729eeabac3d4aa2c79da9c4d94873891c24a` ran the [SWTBot scenarios](https://github.com/carstenartur/sandbox/blob/c352729eeabac3d4aa2c79da9c4d94873891c24a/sandbox_eclipse_help_swtbot_test/src/org/sandbox/jdt/ui/helper/views/SandboxHelpScreenshotsSWTBotTest.java#L963-L1058) on Linux with Xvfb, Temurin 25.0.5 and Sandbox 1.3.13-SNAPSHOT. The 12 workbench tests passed with no skips. The subsequent repository comparison flagged both newly generated PNGs as untracked. The originals below came from artifact `17348526606` with no cropping or reconstruction.

| Figure | Source and visual check | SHA-256 |
| --- | --- | --- |
| [1. Use General Type](../../sandbox_use_general_type_help/images/use-general-type-preview.png) | Names.java retains the constructor and indexed lookup. The declaration and import change. | `a7baf35c1335f5d15baf65f4af504afb5d612f20efe3b43500bbfb314e5874d2` |
| [2. Functional Converter](../../sandbox_functional_converter_help/images/functional-converter-preview.png) | Lengths.java shows both overloads and the boxed intermediate. The two long function declarations extend beyond the right pane. | `646003f65367b77faac8a44aaef5cba2cdb862540e2da00cb6335db67f432902` |

Both scenarios check for a selected change, unchanged source during preview, the expected edit after Finish and exact source restoration after Undo. The [independent repeat run](https://github.com/carstenartur/sandbox/actions/runs/50582677463/job/156079083012) passed all 12 workbench tests and reproduced both committed PNGs byte for byte. The loop screenshot prints the chosen overload. The separate hand-written check collects the values for comparison.

### Which while loops can each tool convert?

A `while` loop can be an input, an output selected by the user, or the result a tool chooses for a particular pipeline. The comparison below keeps track of the direction and the observable behaviour.

| Case | Evidence |
| --- | --- |
| Sandbox, iterator `while` → Stream | The [filter/map/collect regression](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter_test/src/org/sandbox/jdt/ui/tests/quickfix/IteratorLoopToStreamTest.java#L455-L494) requires a mutable `ArrayList` after the rewrite. A separate [sum example](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter_test/src/org/sandbox/jdt/ui/tests/quickfix/IteratorLoopToStreamTest.java#L509-L544) uses an integer reduction. The [iterator protocol tests](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter_test/src/org/sandbox/jdt/ui/tests/quickfix/StreamCoverageTest.java#L291-L302) cover use after the loop, a second `next()`, lambda capture and removal. |
| Sandbox, Stream → user-selected **Iterator while** | The [coverage inputs](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter_test/src/org/sandbox/jdt/ui/tests/quickfix/StreamCoverageTest.java#L54-L84) include inclusive integer and long ranges ending at their maximum value. The [runtime test](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter_test/src/org/sandbox/jdt/ui/tests/quickfix/StreamCoverageTest.java#L106-L113) requires a rewrite, compares original and converted results and checks a second pass. The [source matrix](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter/README.md#source-and-type-coverage) identifies the sources available for each target. |
| IntelliJ IDEA, `while` → enhanced `for` or Stream | The [iterator inspection](https://github.com/JetBrains/intellij-community/blob/69f3bd2fc1129de9078ffd2540ab0cd0ef5b9e6e/java/java-impl-inspections/src/com/siyeh/ig/migration/WhileCanBeForeachInspection.java#L233-L251) checks the loop and references in following statements. A different inspection builds control flow and checks [variable usage](https://github.com/JetBrains/intellij-community/blob/69f3bd2fc1129de9078ffd2540ab0cd0ef5b9e6e/java/java-impl-inspections/src/com/intellij/codeInspection/streamMigration/StreamApiMigrationInspection.java#L459-L485). Its [reader input](https://github.com/JetBrains/intellij-community/blob/69f3bd2fc1129de9078ffd2540ab0cd0ef5b9e6e/java/java-tests/testData/codeInsight/daemonCodeAnalyzer/quickFix/streamApiMigration/bufferedReader/beforeBufferedReaderCollect.java) and [expected output](https://github.com/JetBrains/intellij-community/blob/69f3bd2fc1129de9078ffd2540ab0cd0ef5b9e6e/java/java-tests/testData/codeInsight/daemonCodeAnalyzer/quickFix/streamApiMigration/bufferedReader/afterBufferedReaderCollect.java) turn a `readLine()` loop into `lines().map(String::trim).collect(...)`. |
| IntelliJ IDEA, Stream → loop | The [generator input](https://github.com/JetBrains/intellij-community/blob/69f3bd2fc1129de9078ffd2540ab0cd0ef5b9e6e/java/java-tests/testData/codeInsight/daemonCodeAnalyzer/quickFix/streamToLoop/beforeGenerate.java#L12-L14) and [expected output](https://github.com/JetBrains/intellij-community/blob/69f3bd2fc1129de9078ffd2540ab0cd0ef5b9e6e/java/java-tests/testData/codeInsight/daemonCodeAnalyzer/quickFix/streamToLoop/afterGenerate.java#L12-L24) show an outer `while (true)`, an inner counted loop and a labelled exit when the element limit is exhausted. For an unknown source, the inspection's [iterator option](https://www.jetbrains.com/help/inspectopedia/StreamToLoop.html) generates an iterator **for** in the [custom-source example](https://github.com/JetBrains/intellij-community/blob/69f3bd2fc1129de9078ffd2540ab0cd0ef5b9e6e/java/java-tests/testData/codeInsight/daemonCodeAnalyzer/quickFix/streamToLoop/afterCustomSource.java#L14-L24). It controls which sources qualify. |
| Apache NetBeans and jSparrow, iterator `while` → enhanced `for` | NetBeans' [regression pair](https://github.com/apache/netbeans/blob/539b476674e298ce41a588a5f4a743a5c239fe49/java/java.hints/test/unit/src/org/netbeans/modules/java/hints/jdk/IteratorToForTest.java#L42-L83) applies the fix to a traversal and expects no warning after adding a call to `it.remove()`. jSparrow publishes its own [iterator rule](https://jsparrow.github.io/rules/while-to-for-each.html) and a separate [reader-to-stream rule](https://jsparrow.github.io/rules/buffered-reader-lines.html). |

The [Sandbox binding index](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter/src/org/sandbox/jdt/internal/corext/fix/helper/IteratorLoopBindings.java#L83-L115) identifies the declaration behind each name and checks that every use of its iterator belongs to the traversal. A [loop-to-loop test](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_functional_converter_test/src/org/sandbox/jdt/ui/tests/quickfix/StreamCoverageTest.java#L231-L254) retains a labelled exit and a counter modified in the body. The stream conversion has stricter control-flow requirements.

For Sandbox, the [15 December Maven run](https://github.com/carstenartur/sandbox/actions/runs/49472630819) at `53a33e4` recorded 15 cases in `IteratorLoopToStreamTest`, 68 in `StreamChainToLoopTest` and 159 in `StreamCoverageTest`, including repetitions. The three XML reports in artifact `test-reports-9977` contain no skips, errors or failures.

For IDEA, we compiled the two published before/after pairs separately with Temurin 25.0.5. We removed the editor's `<caret>` marker from each input. For the reader pair, input `" Ada  \n\n Grace\n"` produced `["Ada", "", "Grace"]` on both sides. For the generator pair, both `generate()` and `generateMethodRef()` produced 33 values with sum 138, minimum 0 and maximum 9, before and after. We executed the Java fixtures. The IDEA, NetBeans and jSparrow editor actions were assessed from their sources or documentation.

The reviewed actions did not establish a matching cleanup profile in those products that selects either enhanced `for` or iterator `while` for the *same* supported collection pipeline. For a research comparison, Kayak uses program synthesis for loop-to-stream conversion and illustrates an iterator-`while` filter/map. These examples establish specific capabilities. Ranking analysis depth across tools would require a shared corpus and comparison criteria. [Kayak, Fig. 3](https://www.cprover.org/refactoring/kayak-paper.pdf#page=4)

#### Three identical NetBeans inputs

We extracted the Java strings from three tests in Apache NetBeans’ `IteratorToForTest` at `539b476`. Its [Linux/JDK 21 hint-test job](https://github.com/apache/netbeans/actions/runs/50542746695/job/155957052818) ran all 26 tests in that class with zero failures, errors or skips. For the Sandbox side, use each input verbatim as `src/test/Test.java` in a separate Eclipse project. In **Functional Converter (Sandbox)** select **Enhanced for-loop** and enable iterator-`while` inputs. We ran the production cleanup in the [article’s Eclipse 4.42 installation](https://github.com/carstenartur/sandbox/actions/runs/50588810903) with Java 25.

| NetBeans test and input | NetBeans hint | Sandbox result |
| --- | --- | --- |
| [`whileWithGenericIterator`](https://github.com/apache/netbeans/blob/539b476674e298ce41a588a5f4a743a5c239fe49/java/java.hints/test/unit/src/org/netbeans/modules/java/hints/jdk/IteratorToForTest.java#L189-L212) traverses a `List<String>` using `Iterator<String>` | Generates `for (String str : strings)` | Preview and Apply matched the entire NetBeans expected file byte for byte. A second pass found no edit, and Undo restored the input. |
| [`whileUsedSpecially`](https://github.com/apache/netbeans/blob/539b476674e298ce41a588a5f4a743a5c239fe49/java/java.hints/test/unit/src/org/netbeans/modules/java/hints/jdk/IteratorToForTest.java#L67-L83) removes empty strings with `it.remove()` | Keeps the loop | Keeps the loop |
| [`whileWarningSelf`](https://github.com/apache/netbeans/blob/539b476674e298ce41a588a5f4a743a5c239fe49/java/java.hints/test/unit/src/org/netbeans/modules/java/hints/jdk/IteratorToForTest.java#L42-L65) uses a raw iterator from the enclosing `ArrayList<String>` subclass and casts the element | Generates `for (String s : this)` | Keeps the loop |

We compiled the original, the NetBeans expected file and the Sandbox result separately with `javac --release 17 -Xlint:all` and ran each on a mutable list containing `"red"`, `""` and `"blue"`. Standard output, standard error and the final list agreed across each triple. The removal case printed the two nonempty strings and left `[red, blue]`. The typed case also compiled with `-Werror`. In the subclass example the NetBeans rewrite removed the raw-type warning. All three versions retained the unrelated serialization warning.

### Interactive review and prior work

The [JavaHelper View feature](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_usage_view_feature/feature.xml) is installed separately. Its [view actions](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_usage_view/src/org/sandbox/jdt/ui/helper/views/JavaHelperView.java#L615-L653) expose rename and type selection. [TypeWideningCache](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_usage_view/src/org/sandbox/jdt/ui/helper/views/TypeWideningCache.java) uses the common analyzer. These are source checks. The two cleanup captures do not exercise the view.

The comparison asks whether a tool groups **observed** variable names across declarations by distinct resolved types, displays the conflicts and offers both a rename and a use-based choice of supertypes in that view.

- F. Deißenböck and M. Pizka, [Concise and Consistent Naming](https://doi.org/10.1109/WPC.2005.14), IWPC 2005, [Identifier Dictionary figures and description](https://itestra.com/wp-content/uploads/2020/04/05_itestra_concise_and_consistent_naming.pdf#page=9). This Eclipse prototype already annotated same-name, different-type identifiers. Its current distribution status was not established.
- IntelliJ IDEA documents [standard variable names](https://www.jetbrains.com/help/inspectopedia/StandardVariableNames.html) and [weaker declarations](https://www.jetbrains.com/help/inspectopedia/TypeMayBeWeakened.html) separately. It also documents [loop to stream](https://www.jetbrains.com/help/inspectopedia/Convert2streamapi.html) and [stream to loop](https://www.jetbrains.com/help/inspectopedia/StreamToLoop.html).
- Eclipse JDT provides [Generalize Declared Type](https://help.eclipse.org/latest/rtopic/org.eclipse.jdt.doc.user/reference/ref-menu-refactor.htm). OpenRewrite offers [Use Collection interfaces](https://docs.openrewrite.org/recipes/staticanalysis/usecollectioninterfaces). Apache NetBeans documents [project inspections](https://netbeans.apache.org/tutorial/main/kb/docs/java/code-inspect/).

The reviewed material did not establish the full combination in a competing product. This limited source review supports no claim of exclusivity or priority.

### Constant to Enum in JDT and in the debugger

These JDT examples are public contracts. The conversion in Figure 3 uses a separate, closed example project.

| Historical question | What the source establishes |
| --- | --- |
| What did JDT Core's element codes mean? | At the [Eclipse 2.1 tag](https://github.com/eclipse-jdt/eclipse.jdt.core/blob/63b3ac3c27336eb4db89f37ff9b2e409a2c25c5c/org.eclipse.jdt.core/model/org/eclipse/jdt/core/IJavaElement.java#L37-L111), `IJavaElement` defined 13 numeric kinds. At [4.42](https://github.com/eclipse-jdt/eclipse.jdt.core/blob/dd2c87485ce2f01b4fc88167f1db701dd6540b35/org.eclipse.jdt.core/model/org/eclipse/jdt/core/IJavaElement.java#L40-L145), it defines 17. Comparing names and numbers shows all 13 old assignments survive, including `FIELD = 8` and `METHOD = 9`. The count covers this interface only. |
| How did JDT UI remember the Type Hierarchy mode? | The [2.1 implementation](https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/0acd03144c92231891618321135462845a2e386e/org.eclipse.jdt.ui/ui/org/eclipse/jdt/internal/ui/typehierarchy/TypeHierarchyViewPart.java#L122-L124) called the modes `VIEW_ID_TYPE`, `VIEW_ID_SUPER` and `VIEW_ID_SUB`, with values 2, 0 and 1. It [saved the view index](https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/0acd03144c92231891618321135462845a2e386e/org.eclipse.jdt.ui/ui/org/eclipse/jdt/internal/ui/typehierarchy/TypeHierarchyViewPart.java#L1298-L1302). The current public [names and values](https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/8494eae205031a837f182340942b7bdf1367ec51/org.eclipse.jdt.ui/ui/org/eclipse/jdt/ui/ITypeHierarchyViewPart.java#L61-L77) date from API version 3.3. Version 4.42 still [writes](https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/8494eae205031a837f182340942b7bdf1367ec51/org.eclipse.jdt.ui/ui/org/eclipse/jdt/internal/ui/typehierarchy/TypeHierarchyViewPart.java#L1613-L1616) and [reads](https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/8494eae205031a837f182340942b7bdf1367ec51/org.eclipse.jdt.ui/ui/org/eclipse/jdt/internal/ui/typehierarchy/TypeHierarchyViewPart.java#L1718-L1728) an integer. The `Mode.values()[2]` in the article illustrates what a declaration-order mapping would do. |
| Are all such constants alternative states? | JDT Core's [`IJavaElementDelta`](https://github.com/eclipse-jdt/eclipse.jdt.core/blob/dd2c87485ce2f01b4fc88167f1db701dd6540b35/org.eclipse.jdt.core/model/org/eclipse/jdt/core/IJavaElementDelta.java#L377-L396) has both `getKind()`, which returns one of three values, and `getFlags()`, whose bits can be combined. Counting integer declarations alone cannot measure enum-conversion opportunities. |

For the breakpoint check, take the input and expected output of the released [local cleanup regression](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_int_to_enum_test/src/org/eclipse/jdt/ui/tests/quickfix/Java22/IntToEnumCleanUpTest.java#L90-L145) as separate copies of `test1.E2`. Add an entry point in package `test1` whose `main` calls `new E2().run()`. In each copy run `javac -g -Xlint:all -Werror -d classes E2.java Entry.java`, then `jdb -classpath classes test1.Entry`. Set `stop in test1.E2.process`, type `run` and use `cont` between hits. Temurin 25.0.5 produced these results.

| Observation | Before | After |
| --- | --- | --- |
| First breakpoint | `print status` → `0` | `print status.name()` → `"PENDING"` |
| Second breakpoint | `print status` → `2` | `print status.name()` → `"REJECTED"` |
| Program output | `Pending`, then `Rejected` | `Pending`, then `Rejected` |

The [Maven run's](https://github.com/carstenartur/sandbox/actions/runs/49472630819) XML reports in `test-reports-9977` recorded 121 passing `ConstantToEnumTypeTest` cases, 17 `PublicEnumAdapterTest` cases, 12 `IntToEnumCleanUpTest` cases and four `MultiFileIntToEnumCleanUpTest` cases. No skips occurred in these classes. The [lookup tests](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_int_to_enum_test/src/org/eclipse/jdt/ui/tests/quickfix/Java22/ConstantToEnumTypeTest.java#L140-L175) exercise private tables indexed by ordinal. [Negative cases](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_int_to_enum_test/src/org/eclipse/jdt/ui/tests/quickfix/Java22/ConstantToEnumTypeTest.java#L308-L325) cover writes, escaping tables and gaps in the numeric values. The [public adapter test](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_int_to_enum_test/src/org/eclipse/jdt/ui/tests/quickfix/Java22/PublicEnumAdapterTest.java#L146-L189) compiles the client once, replaces only the service class and checks the result and the client's unchanged bytecode. The adapter is opt-in for qualifying public final classes. Persistence and wire codes need an explicit value mapping. [Compatibility policy](https://github.com/carstenartur/sandbox/blob/v1.3.12/docs/adr/0001-int-enum-compatibility-and-cleanup-impact.md#external-identity)

Figure 3 uses the [1.3.12 Help image](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_int_to_enum_help/images/int-to-enum-coordinated-preview.png) (2057 × 900, SHA-256 `0054a78e689bb529db053a8aaf6e429cb81b62db4e40e274152a5a3d1359ce1e`). The [native SWTBot scenario](https://github.com/carstenartur/sandbox/blob/2c5e5ece7ee4d87ff71bd276340a32b4c94add22/sandbox_eclipse_help_swtbot_test/src/org/sandbox/jdt/ui/helper/views/SandboxHelpScreenshotsSWTBotTest.java#L772-L854) deselects the candidate, checks both source files, applies the change, then verifies that Undo restores both originals. The [patched-host replay](https://github.com/carstenartur/sandbox/actions/runs/50585714134/job/156088393717) produced the same file list, diff and selection. Its PNG differs from the release image only in the vertical scrollbar. The single candidate checkbox and automatic scope expansion in the screenshot require that patched host. [Stock Eclipse project selection](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_int_to_enum/README.md#project-wide-coordinated-migration)

### Replay a historical declaration search

We ran the executable Sandbox Git server with Temurin 25.0.5, H2, Lucene and embeddings disabled. The JAR came from the [JGit contract run](https://github.com/carstenartur/sandbox/actions/runs/49472630796) at `53a33e48c8acde6617b5e054d1cb5538467a7703` (1.3.13-SNAPSHOT), artifact `16848270752`. Its SHA-256 was `2da7c716218ddd3bb56a6360f0bec4d02123ad7e5d7de9443b109b4e6b0f9855`. The requests below ran against the server's HTTP endpoints. The Eclipse steps in the article follow the [released client Help](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_extra_search_help/html/usage.html).

Create a repository on branch `main` and make three commits in order. In A, add `src/main/java/demo/Clock.java` with the following content.

```java
package demo;
class Clock {
    long timeoutMillis() { return 1000L; }
}
```

In B, add only a README. In C, replace the method line with `// timeoutMillis was retired.` and leave the class in place. Start an empty server, create repository `article-clock` and push the branch to its Git URL. The [server guide](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox-jgit-server-webapp/README.md) gives the startup and port settings. The following requests are relative to `/api/search/`. Substitute the local A and C commit IDs in the last request.

| Request or local command | Observed result |
| --- | --- |
| `symbols?repo=article-clock&q=timeoutMillis` | One file at A, with `declaredMethods=timeoutMillis`. The comment in C produced no symbol hit. |
| `types?repo=article-clock&q=Clock` | Two records, one per distinct Java blob. Both declare `demo.Clock`. Only the older blob declares the method. |
| `filehistory?repo=article-clock&q=src/main/java/demo/Clock.java&path=src/main/java/demo/Clock.java` | Three rows in order C, B, A. A and B have the same blob ID. |
| `api-diff?repo=article-clock&commitA=<A>&commitB=<C>` | `Clock.java` appears in `changedFiles` with “methods changed, signatures changed”. The before/after method fields go from `timeoutMillis` to empty. The README is an added file. |
| `git log --reverse --format=%s -StimeoutMillis` | A. C still contains one occurrence of the string in the file. |
| `git log --reverse --format=%s -GtimeoutMillis` | A and C. The patch for C has matching removed and added lines. |
| `git log --reverse --format=%s -- src/main/java/demo/Clock.java` | A and C. B carried the same file unchanged. |
| `git grep -n timeoutMillis HEAD` | Only the comment. Repeating the grep at every revision from `git rev-list --all` found the method text in A and B and the comment in C. |

The Git control used version 2.56.1. Sandbox's historical symbol index returns matching source files and chooses one representative commit per repository/blob. That representative is not a last-seen timestamp. Exact-path history returns each retained occurrence of the path. Git's two pickaxe modes query changes in occurrence count and matching diff lines respectively. [Sandbox provenance policy](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox-jgit-server-webapp/README.md#released-java-project-analysis) · [File-history tests](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox-jgit-server-webapp/tst/org/eclipse/jgit/server/config/ReleasedFileHistoryH2Test.java#L38-L66) · [Git log reference](https://git-scm.com/docs/git-log)

Other tools answer related historical questions. [EGit](https://help.eclipse.org/latest/topic/org.eclipse.egit.doc/help/EGit/User_Guide/Tasks.html#Searching_for_commits) searches commit metadata inside Eclipse. [Sourcegraph](https://sourcegraph.com/docs/code-search/queries) offers diff and commit-message searches as well as declaration search at a specified revision. [CodeShovel](https://github.com/ataraxie/codeshovel#command-line) starts from a file, method, line and revision and traces renames and moves. [Boa](https://boa.cs.iastate.edu/papers/tosem15.pdf) queries syntax trees from multiple revisions to study code evolution (Fig. 10). These are documented comparisons. The three-commit replay used Git and the Sandbox server.

### The three-file pilot

Compare [the fork commit](https://github.com/carstenartur/eclipse.jdt.ui/commit/dd4b6b3252dbb964a762cca4b45452304a50120a) with parent `d28b6598b8effd1fe0f7119191b5c26112dc1da2`. Replacing only the Test and static Assert imports reproduced the three candidate sources exactly in the order shown in the article (2, 5 and 8 cumulative lines). Repeating those substitutions made no further change. This checks the diff only. The [native run](https://github.com/carstenartur/eclipse.jdt.ui/actions/runs/49615756003) tested the combined batch. The three archived Surefire XML files per phase yielded the same six (class, method, outcome) occurrences, all passing. There was no new upstream submission or new Tycho run.

### Replay the inherited-test policy

| Change | Files | Scope of the evidence |
| --- | ---: | --- |
| [Upstream JDT UI #1669](https://github.com/eclipse-jdt/eclipse.jdt.ui/pull/1669), merged September 2024 | 43 (+206/−176 lines) | Platform suites made it possible to run a mix of JUnit 4 and 5 tests. A suite edit can affect many discovered methods. |
| [Upstream JDT UI #2138](https://github.com/eclipse-jdt/eclipse.jdt.ui/pull/2138), merged April 2025 | 30 (+278/−269 lines) | JDT ported `JUnitProjectTestSetup` to Jupiter callbacks. Three consumers in the diff replaced `@Rule` with `@RegisterExtension`. |
| [Released-CLI fork pilot](https://github.com/carstenartur/eclipse.jdt.ui/commit/dd4b6b3252dbb964a762cca4b45452304a50120a), December 2026 | 3 (+8/−8 lines) | Six existing methods moved to Jupiter and passed on both revisions. One reviewed batch. |

The first two rows are independent upstream work. GitHub's file and line counts measure the size of the reviews. Only the third row has a before/after method inventory from this pilot.

At `d28b6598b8effd1fe0f7119191b5c26112dc1da2` we checked 37 refactoring test sources found by searching for `@IgnoreInheritedTests`. All 37 explicitly paired that annotation with `@RunWith(CustomBaseRunner.class)`. To inspect them, run `git grep -l -E '^[[:space:]]*@IgnoreInheritedTests' d28b6598 -- 'org.eclipse.jdt.ui.tests.refactoring/test cases'` in a JDT UI checkout. This counts explicit uses only. The marker itself is inherited. [InlineTempTests1d8](https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/d28b6598b8effd1fe0f7119191b5c26112dc1da2/org.eclipse.jdt.ui.tests.refactoring/test%20cases/org/eclipse/jdt/ui/tests/refactoring/InlineTempTests1d8.java) · [ExtractTempTests13](https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/d28b6598b8effd1fe0f7119191b5c26112dc1da2/org.eclipse.jdt.ui.tests.refactoring/test%20cases/org/eclipse/jdt/ui/tests/refactoring/ExtractTempTests13.java) · [Runner](https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/d28b6598b8effd1fe0f7119191b5c26112dc1da2/org.eclipse.jdt.ui.tests.refactoring/test%20cases/org/eclipse/jdt/ui/tests/CustomBaseRunner.java)

For the discovery replay, give `Base` a public method `inheritedCase()`. Give `Leaf extends Base` a test named `own()` and `Sibling extends Base` a test named `sibling()`. Only `Leaf` opts into the filter. Select **Leaf and Sibling** on the Platform launcher. Record the concrete class, method and outcome from each finished test. All bodies were empty to isolate discovery.

| Runtime and configuration | Leaf ran | Sibling ran | Passed / skipped |
| --- | --- | --- | ---: |
| JUnit 4.13.2 + Vintage, with JDT's original runner, marker and filter | own | inheritedCase, sibling | 3 / 0 |
| Change all three annotations to Jupiter `@Test` and drop the JDT runner and marker | inheritedCase, own | inheritedCase, sibling | 4 / 0 |
| Jupiter plus Sandbox's `@org.sandbox.junit.jupiter.IgnoreInheritedTests` on Leaf and the released support JAR | own | inheritedCase, sibling | 3 / 0 |

For a second, incremental trial, leave `Base.inheritedCase()` and `Sibling.sibling()` on JUnit 4 and move only `Leaf.own()` to Jupiter. With both engines present, Jupiter ran `Leaf.own` and Vintage also ran `Leaf.inheritedCase` plus the two sibling tests. All four passed. Adding the released JAR and its marker removed exactly `Leaf.inheritedCase`. The remaining result was one Jupiter success, two Vintage successes and zero skips. Each trial selected the same two concrete classes.

These five runs used Java 25.0.5, Platform 1.14.4 and the 5.14.4 Jupiter/Vintage engines. The support-enabled runs loaded the Platform service from the actual [1.3.12 support bundle](https://github.com/carstenartur/sandbox/blob/gh-pages/releases/1.3.12/plugins/org.sandbox.junit.migration.support_1.3.12.zRelease.jar). The test dependency is `io.github.carstenartur:sandbox-junit-migration-support:1.3.12`. On the ordinary Java classpath its service entry registers `org.sandbox.junit.jupiter.InheritedTestsFilter`. In PDE the consuming test bundle also needs the service file `META-INF/services/org.junit.platform.launcher.PostDiscoveryFilter` with that provider name. Keep the JUnit 4 marker and runner on the legacy classes. The same support JAR also supplies adapters for `ExternalResource` at per-test and per-class scope. [Support-library and PDE setup](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox-junit-migration-support/README.md)

Project ownership is a separate lifecycle question. JDT's `ProjectTestSetup` permits nesting, records the project it created and restores the previous auto-build setting during teardown. A direct port can check both the owning and nested calls against the workspace. [JDT workspace fixture](https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/d28b6598b8effd1fe0f7119191b5c26112dc1da2/org.eclipse.jdt.ui.tests/ui/org/eclipse/jdt/ui/tests/core/rules/ProjectTestSetup.java)

### Direct port of the parameterized loop test

The [one-file patch](fixtures/jdt-ui/convert-loop-operation-jupiter.patch) applies to the actual [R4_40 test](https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/c922f757b27b7e2b6215db383cec5f8aafd13227/org.eclipse.jdt.ui.tests/ui/org/eclipse/jdt/ui/tests/quickfix/ConvertLoopOperationTest.java), the one reported as `PARAMETERIZED_HIERARCHY_OUTSIDE_SCOPE`. Its source blob is also identical at the later three-class pilot baseline. In a checkout of either revision, save the patch, run `git apply --check /path/to/convert-loop-operation-jupiter.patch`, then `git apply /path/to/convert-loop-operation-jupiter.patch`. Select the class on the JUnit Platform before and after applying it.

The original test subclasses `ConvertForLoopOperation`, invokes `super(null)` and feeds two public fields from its provider. The tested [`ConvertLoopOperation.modifyBaseName`](https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/c922f757b27b7e2b6215db383cec5f8aafd13227/org.eclipse.jdt.core.manipulation/core%20extension/org/eclipse/jdt/internal/corext/fix/ConvertLoopOperation.java#L197) is public and static. The patch passes the existing provider rows as method parameters. The [test-bundle manifest](https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/c922f757b27b7e2b6215db383cec5f8aafd13227/org.eclipse.jdt.ui.tests/META-INF/MANIFEST.MF) already imports the Jupiter API, parameters and provider packages. We checked the provider body byte for byte and verified the patch applies and reverses cleanly. The class containing the production method has the same source blob at R4_40 and R4_42.

Both isolated runs compiled with Temurin 25.0.5 (`--release 17`) against Eclipse 4.42 and selected the original fully qualified test class. Vintage ran all 31 rows, and Jupiter ran all 31 rows from the same provider. Each run had 31 distinct invocation labels and zero failures or skips. We repeated the classpath trial in two separate native Eclipse/Equinox workspaces, loading each compiled version as a test bundle. Both native runs also found and passed all 31 invocations, with zero skipped. For the first row Vintage displayed `testModifybasename[0]` and Jupiter displayed `[1] children, Child`. The two inventories therefore agree on input rows and outcomes and differ on display names. In the archived Tycho XML, none of the 3,975 entries in either phase named this class or its test method. The [R4_40 quick-fix suite](https://github.com/eclipse-jdt/eclipse.jdt.ui/blob/c922f757b27b7e2b6215db383cec5f8aafd13227/org.eclipse.jdt.ui.tests/ui/org/eclipse/jdt/ui/tests/quickfix/QuickFixTestSuite.java) does not explicitly select it. This directly authored patch and its 31 targeted invocations are separate from the released CLI's six-test pilot.

### Comparing the same assertion

Paste this compilation unit into a project with JUnit 4.13.2 and Jupiter 5.14.4. The test is already discoverable by Jupiter. This isolates the assertion migration. Put the file back to its original state before each tool run.

```java
package example;
public class Currency {
    @org.junit.jupiter.api.Test
    public void verifiesCurrency() {
        String code = System.getProperty("article.currency", "EUR");
        org.junit.Assert.assertEquals("currency", "EUR", code);
        Local.assertEquals("currency", "EUR", code);
    }
    static class Local {
        static void assertEquals(String label, String expected, String actual) {}
    }
}
```

With the default property the test must pass. On a second run with `-Darticle.currency=USD`, inspect the failure's expected value (`EUR`), actual value (`USD`) and message prefix (`currency`). Require the call to `Local` to remain identical. In Eclipse we ran the Sandbox JUnit cleanup with only the master switch and **Assert** enabled. Preview and Apply agreed, a second pass had no changes, and Undo restored the input. We compiled the input and applied source using `javac --release 17 -Xlint:all -Werror` on Java 25 and checked the failure fields from both assertion APIs.

| Product | Repeat or inspect | Evidence obtained |
| --- | --- | --- |
| Sandbox | Run the three-string project above | Jupiter received `("EUR", code, "currency")`. The two property settings and the unrelated call met all expectations. |
| OpenRewrite | Run [AssertToAssertions](https://docs.openrewrite.org/recipes/java/testing/junit5/asserttoassertions) with both JUnit versions available | We also fed the complete Java input of its published ten-call regression to Sandbox. The result matched the complete expected file byte for byte after extracting the Java text blocks. [Regression](https://github.com/openrewrite/rewrite-testing-frameworks/blob/fe10610d7e8bef903ed657530988fddba99b7b83/src/test/java/org/openrewrite/java/testing/junit5/AssertToAssertionsTest.java#L265-L311) |
| IntelliJ IDEA | Apply [JUnit 5 obsolete assertions](https://www.jetbrains.com/help/inspectopedia/JUnit5AssertionsConverter.html) to the JUnit call | We ran the Java input of IDEA's test through Sandbox with the caret marker removed. Both outputs use the same arguments. IDEA's expected file uses a qualified call and retains the JUnit 4 wildcard import. Sandbox rewrites the static wildcard import to Jupiter. [Quick-fix test](https://github.com/JetBrains/intellij-community/blob/69f3bd2fc1129de9078ffd2540ab0cd0ef5b9e6e/plugins/junit/java-tests/test/com/intellij/execution/junit/codeInspection/JavaJUnit5AssertionsConverterInspectionTest.kt#L78-L102) |
| Apache NetBeans | Inspect the action offered on the same input and record its target API | The published hint we found fixes swapped arguments in legacy `junit.framework.Assert`. Its regression keeps the failure message first. It supplies no result for the currency migration. [Hint test](https://github.com/apache/netbeans/blob/539b476674e298ce41a588a5f4a743a5c239fe49/java/java.hints/test/unit/src/org/netbeans/modules/java/hints/testing/TinyTest.java#L157-L175) |

The independent native executions used the Sandbox bundles from the [Linux installation built for this article](https://github.com/carstenartur/sandbox/actions/runs/50588810903), Eclipse 4.42, Temurin 25.0.5. The OpenRewrite and IntelliJ columns compare their versioned expected outputs with newly produced Sandbox outputs on the same source. The three competitor products were not launched together. The separate [loop comparison](#which-while-loops-can-each-tool-convert) covers iterator use, reader loops and output forms.

### TriggerPattern replay

The [three-file encoding project](../../sandbox_triggerpattern_test/src/org/sandbox/jdt/internal/ui/wizard/EncodingRuleProjectTest.java) contains the sources and calls used to take the expression from an edited return statement through variable selection, a preview affecting two files, Apply, an empty second preview and Undo. Run its plug-in test in a prepared Sandbox checkout with Java 25. The ordinary full-reactor Maven verification also includes it.

```sh
xvfb-run -a ./mvnw -pl sandbox_triggerpattern_test -Dtest=EncodingRuleProjectTest test
```

The plug-in test itself was recompiled and run in Equinox with its actual `EclipseJava22` fixture and JUnit Jupiter. One test was found and passed. Apply was checked for new Eclipse compiler diagnostics, and Undo restored the original sources and diagnostic inventory.

We also replayed those production APIs in the Linux Eclipse installation above, using a Java 17 project and the three files named in the article. The project trial scanned all three. `Export.encode(text)` and `Label.encode(label)` each changed to the `Charset` overload and shed their obsolete throws clause. The Latin-1 call and the custom device call shared the untouched third file. The device accepted both a `String` and a `Charset`, returning 42 and 99 respectively, so an incorrectly widened rule could still compile. We compiled both source trees with `--release 17 -Xlint:all -Werror` and ran all four methods. The UTF-8 results were both `C3 A9`, Latin-1 was `E9` and the device returned `2A` in both runs. The second preview had zero edits and Undo restored the source of every unit. Figure 6 is the separately captured wizard screen.

[ProjectRuleRefactoringTest](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_triggerpattern_test/src/org/sandbox/jdt/internal/ui/wizard/ProjectRuleRefactoringTest.java#L154-L192) supplies the two compilation units and the following complete paired rule. Run only the first rule for the rejection case, then use both on the same initial sources.

```text
<!id: encoding-and-caller>
new java.lang.String($bytes, "UTF-8")
=> new java.lang.String($bytes, java.nio.charset.StandardCharsets.UTF_8)
;;
{ try { return sample.decode(bytes); } catch(java.io.UnsupportedEncodingException e) { return ""; } }
=> { return sample.decode(bytes); }
;;
```

The previous Maven run covers the refactoring API. A separate Temurin 25.0.5 compilation with `javac -Xlint:all -Werror Sample.java Caller.java` accepted the baseline, rejected the manually rewritten constructor and removed throws clause with the original caller (exception never thrown), and accepted the paired edit. This does not exercise the wizard. [A different rule](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_triggerpattern_test/src/org/sandbox/jdt/internal/ui/wizard/ProjectRuleRefactoringTest.java#L36-L56) checks preview, apply, zero changes on a second pass and Undo.

### Reproduce the arithmetic and encoding checks

For the 64-bit example, put the method body from the article in `public static long store(int[] words, long value)`. In the same Eclipse installation, run the mathematics cleanup with the options below. The native `MathematicalCleanUpCore` preview reported `VERIFIED_SOURCE_TASK`. It changed only the return expression, reported arithmetic operations 4 → 2 and left the cost of the stores outside that count. The applied source matched the preview. A second pass left the file unchanged and Undo restored the original.

```properties
cleanup.mathematics=true
cleanup.mathematics.numericKinds=INT,LONG
cleanup.mathematics.safetyProfile=PRESERVE_JAVA
cleanup.mathematics.workBudget=1000000
cleanup.mathematics.maxStates=20000
```

Compile and run the original and the generated method with the same inputs. We tested the cross product of `0`, `-1`, `Long.MIN_VALUE`, `Long.MAX_VALUE`, `0x1234_5678_abcd_ef01L` and `0x0000_0002_8000_0001L` with a null array and arrays of lengths 0, 1, 2 and 3. All 30 cases agreed with the expected return value and the entire expected array in each version. With fewer than two slots the catch returns `value >>> 32`. A one-slot array keeps its first write. With at least two slots the method returns `value`, and later slots keep their initial contents. The [release regression](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_math_cleanup_test/src/org/sandbox/jdt/math/tests/JavaTaskOptimizationTest.java) additionally exercises aliased arrays, reassignment, authored comments and Undo. [Java shift semantics](https://docs.oracle.com/javase/specs/jls/se25/html/jls-15.html#jls-15.19)

For the independent factoring check, the seven embedded Regelsuche JARs matched the [Sandbox 1.3.12 runtime receipt](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_math_cleanup/lib/qualification.json). Its SDK is `io.github.carstenartur:regelsuche-optimization-sdk:0.5.5`, SHA-256 `5055f8b42a6e413babae1ab0f53b1ebab4d14470eba700321a2e9ee0f000df66`. Save the following two blocks as `Probe.java` and `Check.java`. The commands below use the JARs embedded in the [released mathematics plug-in](https://github.com/carstenartur/sandbox/tree/gh-pages/releases/1.3.12/plugins).

```sh
unzip -j /path/to/eclipse/plugins/sandbox_math_cleanup_1.3.12.jar 'lib/*.jar' -d math-lib
javac -Xlint:all -Werror -cp 'math-lib/*' Probe.java Check.java
java -cp '.:math-lib/*' Probe
java Check
```

The released SDK proposed `j_int_multiply(x, j_int_add(y, z))` under `PRESERVE_JAVA` and returned `Verified` when asked to reverify the candidate. The Java cross-check covered 343 triples and printed `NaN vs 0.0` for the floating-point counterexample. These are semantic checks. No elapsed-time measurement was taken.

```java
import java.util.*;
import de.regelsuche.ast.*;
import de.regelsuche.search.program.JointComputationPlan;
import de.regelsuche.sdk.optimization.*;
class Probe {
    public static void main(String[] args) {
        var x = new VariableExpr("x");
        var y = new VariableExpr("y");
        var z = new VariableExpr("z");
        var expr = JavaExpressions.operation(NumericKind.INT, NumericOperation.ADD,
            JavaExpressions.operation(NumericKind.INT, NumericOperation.MULTIPLY, x, y),
            JavaExpressions.operation(NumericKind.INT, NumericOperation.MULTIPLY, x, z));
        var t = NumericKind.INT.type();
        var plan = new JointComputationPlan(Map.of("x", t, "y", t, "z", t),
            Map.of(), List.of(new JointComputationPlan.Output("answer", t, expr)));
        var request = new OptimizationRequest(plan, SourceEvaluationTrace.fromPlan(plan),
            Set.of(NumericKind.INT), ComputationOptimizer.SEMANTICS_REVISION,
            Set.of(), SafetyProfile.PRESERVE_JAVA, OptimizationGoal.LOWER_ESTIMATED_RUNTIME,
            OptimizationBudget.DEFAULT, CheckedPolicy.NONE);
        var optimizer = new ComputationOptimizer();
        var result = optimizer.optimize(request, CancellationToken.NONE);
        if (!(result instanceof OptimizationResult.Candidate c)) throw new AssertionError(result);
        System.out.println(c.plan().outputExpressions());
        System.out.println(optimizer.reverify(request, c, CancellationToken.NONE));
    }
}
```

```java
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
class Check {
    public static void main(String[] args) throws Exception {
        String text = "\u00e9";
        var hex = HexFormat.of().withUpperCase();
        if (!hex.formatHex(text.getBytes("UTF-8")).equals("C3A9")
            || !hex.formatHex(text.getBytes(StandardCharsets.UTF_8)).equals("C3A9")
            || !hex.formatHex(text.getBytes("ISO-8859-1")).equals("E9"))
            throw new AssertionError();
        int[] values = {Integer.MIN_VALUE, -2, -1, 0, 1, 2, Integer.MAX_VALUE};
        for (int x : values) for (int y : values) for (int z : values)
            if (x*y + x*z != x*(y+z)) throw new AssertionError();
        double x = Double.MAX_VALUE, y = 2, z = -2;
        System.out.println((x*y + x*z) + " vs " + x*(y+z));
    }
}
```

## Before submission

1. On a fresh Java 25 / Eclipse 2026-12 installation, confirm p2 access and repeat the one-test exercise. Record the discovered method before and after, and verify Undo. Live p2 access was not confirmed from the review environment.
2. On the fresh installation, check the **Generalize this change…** editor gesture and **Choose variables to generalize…** against the three-file example. The authoring and refactoring APIs, compiled outputs, second pass and Undo were exercised separately from Figure 6.
3. Obtain author approval and agree on AI disclosure. Check the images and full-size links in the final Pages layout before submitting to Eclipse Community News or the newsletter.
