# Editorial QA: Beyond Quick Fixes

[Article](../articles/eclipse-community-java-modernization.md) · Evidence reviewed 19 December 2026

This review checked the published release, existing CI reports and original Eclipse captures. It is not a new execution of the article on an installed release.

## Release and attribution

- [Sandbox 1.3.12](https://github.com/carstenartur/sandbox/releases/tag/v1.3.12) resolves to `55729e775c58bf67d32bfdcd73fcfb1f24ac7277`. The [release record](https://github.com/carstenartur/sandbox/releases/download/v1.3.12/release-evidence.json) names the versioned p2 site. The [distribution report](https://github.com/carstenartur/sandbox/releases/download/v1.3.12/verification.json) lists the JUnit, TriggerPattern and mathematics features at 1.3.12 on Eclipse 2026-12, Linux GTK x86_64. The [published p2 directory](https://github.com/carstenartur/sandbox/tree/gh-pages/releases/1.3.12) contains the repository metadata and a matching verification report.
- The [patched JDT UI host](https://github.com/carstenartur/sandbox/blob/v1.3.12/docs/patched-jdt-ui-delivery.md) in Figure 4 is separate from the standard installation. The [cleanup review action](https://github.com/carstenartur/sandbox/blob/v1.3.12/GITHUB_ACTIONS.md) proposes Java-only edits, not the four-file operation.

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

The three original full-size PNGs (Figures 3–5) were visually inspected. Their release URLs returned `image/png` and their SHA-256 digests matched the repository and the respective CI artifacts. GitHub's Markdown renderer resolved the three images, alt text and full-size links. The two new baseline images are documented below.

| Figure | What the evidence establishes |
| --- | --- |
| [3. StringsTest](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_junit_cleanup_help/images/junit-strings-pinned.provenance.json) | [Native preview run](https://github.com/carstenartur/sandbox/actions/runs/49415024009/job/152129030002): `PinnedJUnitPreviewSWTBotTest` passed. The two import edits match the tested patch. `removeTrailingCharacters` passed in both XML reports. The message-order example is a separate regression. |
| [4. Shared fixture](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_junit_cleanup_help/images/junit-workspace-setup-pinned.provenance.json) | `PinnedCoordinatedJUnitPreviewSWTBotTest` passed in the same job. Three Java sources and one manifest were selected; the superclass was not. The test checks Apply, diagnostics, Undo and exclusion. The two consumers had seven and five passing cases in each phase. |
| [5. Rule authoring](https://raw.githubusercontent.com/carstenartur/sandbox/v1.3.12/sandbox_triggerpattern_help/images/new-hint-rule-wizard.png) | [Help run, 15 December, attempt 2](https://github.com/carstenartur/sandbox/actions/runs/49431313089/job/152275183355) ran `captureNewHintRuleWizard`. The screenshot shows manual entry and language validation, not a successful project trial. |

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

Both scenarios check for a selected change, unchanged source during preview, the expected edit after Finish and exact source restoration after Undo. The loop screenshot prints the chosen overload. The separate hand-written check collects the values for comparison.

### Interactive review and prior work

The [JavaHelper View feature](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_usage_view_feature/feature.xml) is installed separately. Its [view actions](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_usage_view/src/org/sandbox/jdt/ui/helper/views/JavaHelperView.java#L615-L653) expose rename and type selection. [TypeWideningCache](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_usage_view/src/org/sandbox/jdt/ui/helper/views/TypeWideningCache.java) uses the common analyzer. These are source checks. The two cleanup captures do not exercise the view.

The comparison asks whether a tool groups **observed** variable names across declarations by distinct resolved types, displays the conflicts and offers both a rename and a use-based choice of supertypes in that view.

- F. Deißenböck and M. Pizka, [Concise and Consistent Naming](https://doi.org/10.1109/WPC.2005.14), IWPC 2005, [Identifier Dictionary figures and description](https://itestra.com/wp-content/uploads/2020/04/05_itestra_concise_and_consistent_naming.pdf#page=9). This Eclipse prototype already annotated same-name, different-type identifiers. Its current distribution status was not established.
- IntelliJ IDEA documents [standard variable names](https://www.jetbrains.com/help/inspectopedia/StandardVariableNames.html) and [weaker declarations](https://www.jetbrains.com/help/inspectopedia/TypeMayBeWeakened.html) separately. It also documents [loop to stream](https://www.jetbrains.com/help/inspectopedia/Convert2streamapi.html) and [stream to loop](https://www.jetbrains.com/help/inspectopedia/StreamToLoop.html).
- Eclipse JDT provides [Generalize Declared Type](https://help.eclipse.org/latest/rtopic/org.eclipse.jdt.doc.user/reference/ref-menu-refactor.htm). OpenRewrite offers [Use Collection interfaces](https://docs.openrewrite.org/recipes/staticanalysis/usecollectioninterfaces). Apache NetBeans documents [project inspections](https://netbeans.apache.org/tutorial/main/kb/docs/java/code-inspect/).

The reviewed material did not establish the full combination in a competing product. This limited source review supports no claim of exclusivity or priority.

### The three-file pilot

Compare [the fork commit](https://github.com/carstenartur/eclipse.jdt.ui/commit/dd4b6b3252dbb964a762cca4b45452304a50120a) with parent `d28b6598b8effd1fe0f7119191b5c26112dc1da2`. Replacing only the Test and static Assert imports reproduced the three candidate sources exactly in the order shown in the article (2, 5 and 8 cumulative lines). Repeating those substitutions made no further change. This checks the diff only. The [native run](https://github.com/carstenartur/eclipse.jdt.ui/actions/runs/49615756003) tested the combined batch. The three archived Surefire XML files per phase yielded the same six (class, method, outcome) occurrences, all passing. There was no new upstream submission or new Tycho run.

### Comparing the same assertion

Use `org.junit.Assert.assertEquals("currency", "EUR", code)` with a String variable. Check that Jupiter receives `("EUR", code, "currency")`. Check the expected and actual failure fields with USD. Repeat with an unrelated user-defined method of the same name and require no edit. For a separate fixture trial include both consumers, the shared rule and the manifest from Figure 4.

| Source inspected | What its own test checks |
| --- | --- |
| [Sandbox](https://github.com/carstenartur/sandbox/blob/v1.3.12/sandbox_junit_cleanup_test/src/org/eclipse/jdt/ui/tests/quickfix/Java8/MigrationAssertionsTest.java#L57-L92) | Message moves after two numbers |
| [OpenRewrite](https://github.com/openrewrite/rewrite-testing-frameworks/blob/fe10610d7e8bef903ed657530988fddba99b7b83/src/test/java/org/openrewrite/java/testing/junit5/AssertToAssertionsTest.java#L276-L302) | Three strings, message moves last |
| [IntelliJ IDEA](https://github.com/JetBrains/intellij-community/blob/69f3bd2fc1129de9078ffd2540ab0cd0ef5b9e6e/plugins/junit/java-tests/test/com/intellij/execution/junit/codeInspection/JavaJUnit5AssertionsConverterInspectionTest.kt#L78-L102) | Three strings, Jupiter test annotation already present |
| [Apache NetBeans](https://github.com/apache/netbeans/blob/539b476674e298ce41a588a5f4a743a5c239fe49/java/java.hints/test/unit/src/org/netbeans/modules/java/hints/testing/TinyTest.java#L157-L175) | A different hint swaps expected and actual in junit.framework.Assert |

These observations come from versioned source. The four products were not run side by side. No absence of functionality, performance comparison or ranking follows.

### TriggerPattern replay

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

Use Temurin 25.0.5 and the [standalone JAR](https://github.com/carstenartur/sandbox/blob/e6ffe16fa879b42fb99bc18d201b994c3d4dc7f2/sandbox_math_cleanup/lib/regelsuche-optimization-sdk.jar) with SHA-256 `d5b078bbd4780278bb443be3610bcdad058c993a5b3b36ebf5902cb85d082b7a`. This is a separate SDK snapshot (`0.5.3-issue1657-5ae21899f77c`). It does not identify the SDK in Sandbox 1.3.12. Save the two blocks as `Probe.java` and `Check.java` beside the JAR.

```sh
javac -Xlint:all -Werror -cp regelsuche-optimization-sdk.jar Probe.java Check.java
java -cp .:regelsuche-optimization-sdk.jar Probe
java Check
```

The optimizer returned `j_int_multiply(x, j_int_add(y, z))` and re-verification returned `Verified`. The Java cross-check completed all 343 triples and the byte checks and printed `NaN vs 0.0`. These checks do not measure speed.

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
2. Replay the unsaved `String.getBytes` edit on a Java project. Check the resolved receiver, imports and exception handling. For `"\u00e9"`, expect UTF-8 `C3 A9` and unchanged ISO-8859-1 `E9`. Cancel must preserve the source; after Apply a second pass should offer no repeat edit. The byte values were checked independently, not by running this exact wizard trial.
3. Obtain author approval and agree on AI disclosure. Check the images and full-size links in the final Pages layout before submitting to Eclipse Community News or the newsletter.
