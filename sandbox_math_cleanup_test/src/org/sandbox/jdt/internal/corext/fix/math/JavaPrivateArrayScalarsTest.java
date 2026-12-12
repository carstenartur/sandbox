/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import static org.sandbox.jdt.internal.corext.fix.math.JavaPrivateArrayReuseTest.*;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import javax.tools.ToolProvider;
import org.eclipse.jdt.core.dom.NodeFinder;
import org.eclipse.jdt.core.dom.Statement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import de.regelsuche.sdk.optimization.CancellationToken;

class JavaPrivateArrayScalarsTest {
    @TempDir Path directory;
    private static final String SOURCE = """
            public class Sample {
                public static long[] run(long[] input) {
                    final long[] snapshot = input.clone();
                    long[] moments = new long[2];
                    for (int position = 0; position < snapshot.length; position++) {
                        long sample = snapshot[position];
                        moments[0] += sample;
                        moments[1] += sample * sample;
                    }
                    return new long[] {moments[0], moments[1]};
                }
            }
            """; //$NON-NLS-1$

    @Test void integerMomentsUseOwnedSnapshotsAndPreserveOverflowAndEmptyInputs() throws Exception {
        for (String source : List.of(SOURCE, SOURCE.replace("moments", "totals").replace("snapshot", "ownedValues"))) { //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
            var analysis = analyze(source, options());
            var region = privateRegions(analysis).getFirst();
            assertEquals(JavaPrivateArrayEvidence.Kind.SCALAR_LOCALS, region.privateArray().kind());
            assertEquals(2, region.privateArray().storageNames().size());
            String generated = apply(source, analysis);
            assertFalse(generated.contains("new long[2]"), generated); //$NON-NLS-1$
            assertTrue(generated.contains("input.clone()"), generated); //$NON-NLS-1$
            try (var before = compile(source); var after = compile(generated)) {
                var original = before.loadClass("Sample").getMethod("run", long[].class); //$NON-NLS-1$ //$NON-NLS-2$
                var optimized = after.loadClass("Sample").getMethod("run", long[].class); //$NON-NLS-1$ //$NON-NLS-2$
                for (long[] values : new long[][]{{}, {0}, {Long.MIN_VALUE, -1, 0, 3, Long.MAX_VALUE}, new long[257]})
                    assertArrayEquals((long[]) original.invoke(null, (Object) values), (long[]) optimized.invoke(null, (Object) values));
                assertEquals(cause(original, null), cause(optimized, null));
            }
            assertTrue(privateRegions(analyze(generated, options())).isEmpty());
        }
    }

    @Test void orderSensitiveIndependentLanesKeepEveryIntegerUpdate() throws Exception {
        String source = """
                public class Sample {
                    public static int run(int terms, int seed) {
                        int[] state = new int[2];
                        for (int step = 0; step < terms; step++) {
                            state[0] = (state[0] << 5) - state[0] + seed + step;
                            state[1] ^= (seed << step) + step;
                        }
                        return state[0] ^ state[1];
                    }
                }
                """; //$NON-NLS-1$
        var analysis = analyze(source, options());
        assertEquals(1, privateRegions(analysis).size(), analysis.diagnostics().toString());
        try (var before = compile(source); var after = compile(apply(source, analysis))) {
            var original = before.loadClass("Sample").getMethod("run", int.class, int.class); //$NON-NLS-1$ //$NON-NLS-2$
            var optimized = after.loadClass("Sample").getMethod("run", int.class, int.class); //$NON-NLS-1$ //$NON-NLS-2$
            for (int terms : new int[]{-7, 0, 1, 2, 17, 1000})
                for (int seed : new int[]{Integer.MIN_VALUE, -1, 0, 1, Integer.MAX_VALUE})
                    assertEquals(original.invoke(null, terms, seed), optimized.invoke(null, terms, seed));
        }
    }

    @Test void noAssumedOwnershipEffectsOrCrossLaneDependencies() {
        for (String source : List.of(
                SOURCE.replace("input.clone()", "input"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("long[] moments", "System.identityHashCode(snapshot); long[] moments"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("long sample = snapshot[position];", "snapshot[position] = 3; long sample = snapshot[position];"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("sample * sample", "sample * moments[0]"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("moments[0] += sample;", "System.out.println(sample); moments[0] += sample;"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("sample * sample", "sample / (position - 2)"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("moments[0] += sample;", "moments[0] /= sample;"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("moments[0] += sample;", "moments[0] %= sample;"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("return new long[] {moments[0], moments[1]};", "return moments;"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("moments[0] += sample;", "moments[0] += moments[1];"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("snapshot.length", "snapshot.length + 1"))) { //$NON-NLS-1$ //$NON-NLS-2$
            assertTrue(privateRegions(analyze(source, options())).isEmpty(), source);
        }
    }

    @Test void explicitStorageContractHasIndependentDefaultsAndValidation() {
        var defaults = JavaContextTestSupport.options();
        assertFalse(defaults.privateArrayStorage());
        assertEquals("false", defaults.toMap().get(MathCleanUpOptions.PRIVATE_ARRAY_STORAGE)); //$NON-NLS-1$
        assertTrue(privateRegions(analyze(SOURCE, defaults)).isEmpty());
        var values = new HashMap<>(options().toMap());
        values.put(MathCleanUpOptions.MATHEMATICAL_OPT_IN, "true"); //$NON-NLS-1$
        assertThrows(IllegalArgumentException.class, () -> MathCleanUpOptions.parse(values, 17));
        values.put(MathCleanUpOptions.MATHEMATICAL_OPT_IN, "false"); //$NON-NLS-1$
        values.put(MathCleanUpOptions.GOAL, "READABILITY"); //$NON-NLS-1$
        assertThrows(IllegalArgumentException.class, () -> MathCleanUpOptions.parse(values, 17));
        values.put(MathCleanUpOptions.GOAL, "LOWER_ESTIMATED_RUNTIME"); //$NON-NLS-1$
        values.put(MathCleanUpOptions.WORK_BUDGET, "100"); //$NON-NLS-1$
        assertTrue(privateRegions(analyze(SOURCE, MathCleanUpOptions.parse(values, 17))).isEmpty());
    }

    @Test void independentReplayRejectsDifferentInitialValueLaneAndUpdate() {
        var analysis = analyze(SOURCE, options());
        var region = privateRegions(analysis).getFirst();
        var before = JavaEarlyExitGuardFactsTest.parse(SOURCE);
        var statements = region.sourcePlan().nodes().stream()
                .map(anchor -> (Statement) NodeFinder.perform(before, anchor.offset(), anchor.length())).toList();
        String first = region.privateArray().storageNames().getFirst();
        String second = region.privateArray().storageNames().get(1);
        for (String changed : List.of(region.replacement().replace(first + " = 0", first + " = 1"), //$NON-NLS-1$ //$NON-NLS-2$
                region.replacement().replace("return new long[] {" + first, "return new long[] {" + second), //$NON-NLS-1$ //$NON-NLS-2$
                region.replacement().replace("sample * sample", "sample + sample"))) { //$NON-NLS-1$ //$NON-NLS-2$
            var plan = JavaSourceRewritePlan.replaceStatementRange(before, SOURCE, statements, changed);
            var forged = new MathematicalAnalysis.VerifiedRegion(region.offset(), region.length(), null, null,
                    region.original(), changed, null, plan, null, null, null, null, null, null, null, null, null, null, null, region.privateArray());
            String generated = SOURCE.substring(0, region.offset()) + changed + SOURCE.substring(region.offset() + region.length());
            var after = JavaEarlyExitGuardFactsTest.parse(generated);
            var work = new JavaValueSourceSummary.Work(options().workBudget(), options(), CancellationToken.NONE);
            var edit = new MathematicalAnalysis.Replacement(region.offset(), region.length(), changed, "test"); //$NON-NLS-1$
            assertThrows(IllegalArgumentException.class, () -> JavaPrivateArrayScalars.verifyCombined(before, after, SOURCE,
                    generated, forged, List.of(edit), options(), work));
        }
    }

    private URLClassLoader compile(String source) throws Exception {
        Path output = Files.createTempDirectory(directory, "private-scalars"); //$NON-NLS-1$
        Path file = output.resolve("Sample.java"); //$NON-NLS-1$
        Files.writeString(file, source, StandardCharsets.UTF_8);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "17", //$NON-NLS-1$ //$NON-NLS-2$
                "-Xlint:all", "-Werror", "-d", output.toString(), file.toString())); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        return new URLClassLoader(new URL[]{output.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
    private static String cause(java.lang.reflect.Method method, long[] input) throws Exception {
        try { return Arrays.toString((long[]) method.invoke(null, (Object) input)); }
        catch (java.lang.reflect.InvocationTargetException failure) { return failure.getCause().getClass().getName(); }
    }
}
