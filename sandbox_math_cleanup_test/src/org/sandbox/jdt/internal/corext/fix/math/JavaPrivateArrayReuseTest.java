/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.function.IntUnaryOperator;
import javax.tools.ToolProvider;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jdt.core.dom.ForStatement;
import org.eclipse.jdt.core.dom.NodeFinder;
import org.eclipse.jface.text.Document;
import org.eclipse.text.edits.TextEdit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import de.regelsuche.sdk.optimization.CancellationToken;

/** Compiled source-level consumers, including observable effects and rejected ownership counterexamples. */
class JavaPrivateArrayReuseTest {
    @TempDir Path directory;
    private static final String SOURCE = """
            import java.util.function.IntUnaryOperator;
            public class Sample {
                public static int run(int[] samples, IntUnaryOperator observe) {
                    int sum = 0;
                    for (int i = 0; i < samples.length; i++) {
                        int[] scratch = new int[4];
                        scratch[0] = samples[i];
                        scratch[1] += observe.applyAsInt(i);
                        scratch[2] = scratch[0] ^ (scratch[1] << 3);
                        sum += scratch[2] + scratch[3];
                    }
                    return sum;
                }
            }
            """; //$NON-NLS-1$

    @Test void resetsOnlyObservedInitialZerosAndPreservesCompleteCalls() throws Exception {
        var result = analyze(SOURCE, options());
        var regions = privateRegions(result);
        assertEquals(1, regions.size(), result.diagnostics().toString());
        assertEquals(List.of(1), regions.getFirst().privateArray().resetCells());
        assertTrue(regions.getFirst().privateArray().allocationContract().contains("allocation-failure")); //$NON-NLS-1$
        String generated = apply(SOURCE, result);
        assertEquals(2, generated.split("new int\\[4\\]", -1).length - 1); //$NON-NLS-1$
        assertTrue(generated.contains("if (samples.length > 1)"), generated); //$NON-NLS-1$
        assertTrue(generated.indexOf("new int[4]") < generated.indexOf("for ("), generated); //$NON-NLS-1$ //$NON-NLS-2$
        try (var before = compile(SOURCE); var after = compile(generated)) {
            for (int[] input : new int[][]{null, {}, {7}, {Integer.MIN_VALUE, -1, 0, 7, Integer.MAX_VALUE}, new int[64]}) {
                for (int failAt : new int[]{-1, 0, 2}) assertEquals(run(before, input, failAt), run(after, input, failAt));
            }
        }
        assertTrue(privateRegions(analyze(generated, options())).isEmpty());
    }

    @Test void unrelatedLongCodecAndRenamedScratchShareTheOrdinaryPath() throws Exception {
        String source = """
                public class Sample {
                    public static long run(long[] words) {
                        long checksum = 0;
                        for (int cursor = 0; cursor < words.length; cursor++) {
                            final long[] pair = new long[2];
                            pair[0] = words[cursor] ^ (words[cursor] >>> 29);
                            pair[1] = (pair[0] << 17) | (pair[0] >>> 47);
                            checksum ^= pair[0] + pair[1];
                        }
                        return checksum;
                    }
                }
                """; //$NON-NLS-1$
        for (String candidate : List.of(source, source.replace("pair", "laneWorkspace").replace("cursor", "position"))) { //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
            var analysis = analyze(candidate, options());
            assertEquals(1, privateRegions(analysis).size(), analysis.diagnostics().toString());
            assertEquals(List.of(), privateRegions(analysis).getFirst().privateArray().resetCells());
            try (var before = compile(candidate); var after = compile(apply(candidate, analysis))) {
                var original = before.loadClass("Sample").getMethod("run", long[].class); //$NON-NLS-1$ //$NON-NLS-2$
                var optimized = after.loadClass("Sample").getMethod("run", long[].class); //$NON-NLS-1$ //$NON-NLS-2$
                for (long[] values : new long[][]{{}, {0}, {Long.MIN_VALUE, -1, 1, Long.MAX_VALUE}, new long[71]})
                    assertEquals(original.invoke(null, (Object) values), optimized.invoke(null, (Object) values));
            }
        }
    }

    @Test void scopeAndCombinedEditsKeepDifferentBuffersAndExactUndo() throws Exception {
        String body = SOURCE.substring(SOURCE.indexOf("for ("), SOURCE.indexOf("return sum;")); //$NON-NLS-1$ //$NON-NLS-2$
        String source = SOURCE.replace("int sum = 0;", "int scratchBuffer = 11; int sum = scratchBuffer;") //$NON-NLS-1$ //$NON-NLS-2$
                .replace("return sum;", body + "return sum;"); //$NON-NLS-1$ //$NON-NLS-2$
        var analysis = analyze(source, options());
        assertEquals(2, privateRegions(analysis).size(), analysis.diagnostics().toString());
        assertNotEquals(privateRegions(analysis).get(0).privateArray().storageNames(), privateRegions(analysis).get(1).privateArray().storageNames());
        String generated = apply(source, analysis);
        try (var before = compile(source); var after = compile(generated)) {
            assertEquals(run(before, new int[]{2, 4, -7, 9}, -1), run(after, new int[]{2, 4, -7, 9}, -1));
        }
    }

    @Test void refusesAliasesEscapesCapturesBranchesAndNonconstantCoordinates() {
        for (String body : List.of(
                "Object escaped = scratch;", //$NON-NLS-1$
                "System.identityHashCode(scratch);", //$NON-NLS-1$
                "int[] alias = scratch;", //$NON-NLS-1$
                "IntUnaryOperator captured = x -> scratch[0] + x;", //$NON-NLS-1$
                "if (i > 0) scratch[0] = 9;", //$NON-NLS-1$
                "scratch[i & 3] = 9;", //$NON-NLS-1$
                "scratch[0] = scratch[1] = 4;", //$NON-NLS-1$
                "i = samples.length;", //$NON-NLS-1$
                "int length = scratch.length;", //$NON-NLS-1$
                "scratch = new int[4];")) { //$NON-NLS-1$
            String source = SOURCE.replace("scratch[0] = samples[i];", body + " scratch[0] = samples[i];"); //$NON-NLS-1$ //$NON-NLS-2$
            assertTrue(privateRegions(analyze(source, options())).isEmpty(), source);
        }
    }

    @Test void consentSelectionBudgetsAndCancellationRemainEffective() {
        assertTrue(privateRegions(analyze(SOURCE, JavaContextTestSupport.options())).isEmpty());
        var values = new HashMap<>(options().toMap());
        values.put(MathCleanUpOptions.WORK_BUDGET, "100"); //$NON-NLS-1$
        assertTrue(privateRegions(analyze(SOURCE, MathCleanUpOptions.parse(values, 17))).isEmpty());
        var ast = JavaEarlyExitGuardFactsTest.parse(SOURCE);
        var cancelled = new NullProgressMonitor(); cancelled.setCanceled(true);
        assertFalse(MathematicalAnalysis.analyze(ast, SOURCE, options(), cancelled, -1, 0,
                JavaEarlyExitGuardFactsTest.environment(ast)).changed());
        var outside = MathematicalAnalysis.analyze(ast, SOURCE, options(), null, 0, 1, JavaEarlyExitGuardFactsTest.environment(ast));
        assertTrue(privateRegions(outside).isEmpty());
        var inside = MathematicalAnalysis.analyze(ast, SOURCE, options(), null, SOURCE.indexOf("scratch[1]"), 1, //$NON-NLS-1$
                JavaEarlyExitGuardFactsTest.environment(ast));
        assertEquals(1, privateRegions(inside).size());
        assertFalse(inside.matches(SOURCE + " ", inside.compilerOptions())); //$NON-NLS-1$
        assertThrows(IllegalArgumentException.class, () -> privateRegions(inside).getFirst().sourcePlan().newEdit(SOURCE + " ")); //$NON-NLS-1$
    }

    @Test void independentSourceReplayRejectsChangedResetAndChangedBody() {
        var analysis = analyze(SOURCE, options());
        var region = privateRegions(analysis).getFirst();
        var before = JavaEarlyExitGuardFactsTest.parse(SOURCE);
        var loop = (ForStatement) NodeFinder.perform(before, region.offset(), region.length());
        for (String changed : List.of(region.replacement().replace("scratch[1] = 0;", "scratch[1] = 1;"), //$NON-NLS-1$ //$NON-NLS-2$
                region.replacement().replace("samples.length > 1", "samples.length > 0"), //$NON-NLS-1$ //$NON-NLS-2$
                region.replacement().replace("sum +=", "sum ^="))) { //$NON-NLS-1$ //$NON-NLS-2$
            var plan = JavaSourceRewritePlan.replaceStatementRange(before, SOURCE, List.of(loop), changed);
            var forged = new MathematicalAnalysis.VerifiedRegion(region.offset(), region.length(), null, null,
                    region.original(), changed, null, plan, null, null, null, null, null, null, null, null, null, null, null, region.privateArray());
            String generated = SOURCE.substring(0, region.offset()) + changed + SOURCE.substring(region.offset() + region.length());
            var after = JavaEarlyExitGuardFactsTest.parse(generated);
            var work = new JavaValueSourceSummary.Work(options().workBudget(), options(), CancellationToken.NONE);
            var edit = new MathematicalAnalysis.Replacement(region.offset(), region.length(), changed, "test"); //$NON-NLS-1$
            assertThrows(IllegalArgumentException.class, () -> JavaPrivateArrayReuse.verifyCombined(before, after, SOURCE,
                    generated, forged, List.of(edit), options(), work));
        }
    }

    @Test void knownZeroAndOneIterationKeepOriginalWhileTwoCanReuse() {
        for (int count : new int[]{0, 1}) {
            String source = SOURCE.replace("i < samples.length", "i < " + count); //$NON-NLS-1$ //$NON-NLS-2$
            assertTrue(privateRegions(analyze(source, options())).isEmpty(), source);
        }
        String source = SOURCE.replace("i < samples.length", "i < 2"); //$NON-NLS-1$ //$NON-NLS-2$
        var result = analyze(source, options());
        assertEquals(1, privateRegions(result).size(), result.diagnostics().toString());
        assertFalse(privateRegions(result).getFirst().replacement().contains("if (")); //$NON-NLS-1$
    }

    static MathCleanUpOptions options() {
        var values = new HashMap<>(JavaContextTestSupport.options().toMap());
        values.put(MathCleanUpOptions.PRIVATE_ARRAY_STORAGE, "true"); //$NON-NLS-1$
        return MathCleanUpOptions.parse(values, 17);
    }
    static MathematicalAnalysis.Analysis analyze(String source, MathCleanUpOptions options) {
        return JavaContextTestSupport.analyze(source, options);
    }
    static List<MathematicalAnalysis.VerifiedRegion> privateRegions(MathematicalAnalysis.Analysis analysis) {
        return analysis.evidence().stream().filter(region -> region.privateArray() != null).toList();
    }
    static String apply(String source, MathematicalAnalysis.Analysis analysis) throws Exception {
        assertFalse(privateRegions(analysis).isEmpty(), analysis.diagnostics().toString());
        var document = new Document(source);
        var undo = analysis.newEdit().apply(document, TextEdit.CREATE_UNDO);
        String generated = document.get();
        undo.apply(document); assertEquals(source, document.get());
        return generated;
    }
    private URLClassLoader compile(String source) throws Exception {
        Path output = Files.createTempDirectory(directory, "private-arrays"); //$NON-NLS-1$
        Path file = output.resolve("Sample.java"); //$NON-NLS-1$
        Files.writeString(file, source, StandardCharsets.UTF_8);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "17", //$NON-NLS-1$ //$NON-NLS-2$
                "-Xlint:all", "-Werror", "-d", output.toString(), file.toString())); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        return new URLClassLoader(new URL[]{output.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
    private record Outcome(Object value, String failure, List<Integer> observed) { }
    private static Outcome run(URLClassLoader loader, int[] samples, int failAt) throws Exception {
        var observed = new ArrayList<Integer>();
        int[] current = samples == null ? null : samples.clone();
        IntUnaryOperator callback = index -> {
            observed.add(index);
            if (index == failAt) throw new IllegalStateException("observe"); //$NON-NLS-1$
            if (current != null && index + 1 < current.length) current[index + 1] ^= 0x13579b;
            return index * 31 - 7;
        };
        try {
            Object value = loader.loadClass("Sample").getMethod("run", int[].class, IntUnaryOperator.class) //$NON-NLS-1$ //$NON-NLS-2$
                    .invoke(null, current, callback);
            return new Outcome(value, null, observed);
        } catch (InvocationTargetException failure) {
            return new Outcome(null, failure.getCause().getClass().getName() + ":" + failure.getCause().getMessage(), observed); //$NON-NLS-1$
        }
    }
}
