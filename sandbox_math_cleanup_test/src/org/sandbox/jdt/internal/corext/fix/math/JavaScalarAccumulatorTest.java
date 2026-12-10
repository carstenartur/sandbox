/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.lang.reflect.InvocationTargetException;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import de.regelsuche.sdk.optimization.OptimizationBudget;

class JavaScalarAccumulatorTest {
    private static final String UNIT = "example/Reduction.java";
    private static final OptimizationBudget BUDGET = new OptimizationBudget(2_000_000, 20_000, 8, 30_000);
    private static final String SOURCE = """
        package example;
        public class Reduction {
            public static int[] run(int[][] left, int[][] right, int[] output, int count) {
                long[] acc = new long[6];
                for (int i = 0; i < count; ++i) {
                    int[] a = left[i];
                    int[] b = right[i];
                    for (int j = 0; j < 6; ++j) { acc[j] += (long)a[j] * b[j]; }
                }
                int[] out = output;
                for (int j = 0; j < 6; ++j) { out[j] = finish(acc[j]); }
                java.util.Arrays.fill(acc, 0L);
                return output;
            }
            private static int finish(long value) { return (int)(value ^ (value >>> 32)); }
        }
        """;
    @TempDir Path temporary;

    @Test void transformsRenamedArraysWithExplicitContractAndPreservesInvalidAndAliasedFallbacks() throws Exception {
        for (String source : List.of(SOURCE, SOURCE.replace("acc", "partial").replace("finish", "reduce")
                .replace("left", "first").replace("right", "second"))) {
            assertEquals("STABLE_INPUTS_EXCLUSIVE_OUTPUT_CONTRACT_REQUIRED",
                JavaScalarAccumulator.analyze(Map.of(UNIT, source), UNIT, List.of(), 8, BUDGET, null).reason());
            var analysis = analyze(source);
            var proposal = analysis.proposal().orElseThrow(() -> new AssertionError(analysis.reason()));
            var changed = proposal.sources().apply(Map.of(UNIT, source));
            assertEquals(Map.of(UNIT, source), proposal.sources().undo(changed));
            assertTrue(changed.get(UNIT).contains("long scalar0 = 0"));
            try (var before = compile(source); var after = compile(changed.get(UNIT))) {
                var random = new Random(0xacc);
                for (int trial = 0; trial < 128; trial++) {
                    int[][] a = new int[3][6], b = new int[3][6];
                    for (int row = 0; row < 3; row++) for (int j = 0; j < 6; j++) { a[row][j] = random.nextInt(); b[row][j] = random.nextInt(); }
                    int count = trial % 5 - 1;
                    int mode = trial % 8;
                    assertEquals(run(before, a, b, count, mode), run(after, a, b, count, mode));
                }
            }
        }
    }

    @Test void rejectsUnprovedEffectsEscapesDivisionAndResourceExhaustion() {
        for (String mutation : List.of(
                SOURCE.replace("int count", "Integer count"),
                SOURCE.replace("return (int)(value ^ (value >>> 32));", "throw new ArithmeticException();"),
                SOURCE.replace("acc[j] += (long)a[j] * b[j]", "acc[j] /= a[j]"),
                SOURCE.replace("(long)a[j] * b[j]", "(long)a[j] * b[j] + acc[(j + 1) % 6]"),
                SOURCE.replace("out[j] = finish", "out[j] += finish"),
                SOURCE.replace("out[j] = finish", "out[j] = ((Reduction)null).finish"),
                SOURCE.replace("out[j] = finish", "out[j] = receiver().finish")
                    .replace("private static int finish", "private static Reduction receiver() { throw new IllegalStateException(); } private static int finish"),
                SOURCE.replace("new long[6]", "new long[receiver().SIZE]").replace("private static int finish",
                    "private static final int SIZE=6; private static Reduction receiver() { throw new IllegalStateException(); } private static int finish"),
                SOURCE.replace("fill(acc, 0L)", "fill(acc, receiver().ZERO)").replace("private static int finish",
                    "private static final long ZERO=0; private static Reduction receiver() { throw new IllegalStateException(); } private static int finish"),
                SOURCE.replace("long[] acc =", "long[] acc =").replace("return output;", "System.out.println(acc); return output;"),
                SOURCE.replace("acc[j] +=", "outstanding = acc; acc[j] +=").replace("public class Reduction {", "public class Reduction { static long[] outstanding;")))
            assertTrue(analyze(mutation).proposal().isEmpty(), mutation);
        assertEquals("WORK_LIMIT", JavaScalarAccumulator.analyze(Map.of(UNIT, SOURCE), UNIT, List.of(), 8,
            new OptimizationBudget(1, 2000, 8, 1000), JavaScalarAccumulator.CallerContract.STABLE_INPUTS_EXCLUSIVE_OUTPUT, null).reason());
        var monitor = new org.eclipse.core.runtime.NullProgressMonitor(); monitor.setCanceled(true);
        assertEquals("CANCELLED", JavaScalarAccumulator.analyze(Map.of(UNIT, SOURCE), UNIT, List.of(), 8,
            BUDGET, JavaScalarAccumulator.CallerContract.STABLE_INPUTS_EXCLUSIVE_OUTPUT, monitor).reason());
        String wrapper = SOURCE.replace("java.util.Arrays.fill", "W.clear")
            + "class W { static void clear(long[] a,long x) { java.util.Arrays.fill(a,x); } }";
        assertTrue(analyze(wrapper).proposal().isPresent());
        for (String mutation : List.of(
                wrapper.replace("class W {", "class W implements Init {")
                    + "interface Init { int VALUE=Recorder.bump(); default void marker() {} } class Recorder { static int value; static int bump() { return ++value; } }",
                wrapper.replace("class W {", "class W { void unused() { assert false; }"),
                wrapper.replace("static void clear", "static synchronized void clear")))
            assertTrue(analyze(mutation).proposal().isEmpty(), mutation);
    }

    @Test void rejectsMutableLoopControlsAndParenthesizedWrites() throws Exception {
        String update = "acc[j] += (long)a[j] * b[j];"; //$NON-NLS-1$
        for (String mutation : List.of(
                SOURCE.replace(update, "(count) = 0; " + update), //$NON-NLS-1$
                SOURCE.replace(update, "(j) = 5; " + update), //$NON-NLS-1$
                SOURCE.replace(update, "int changed = (count = 0); " + update), //$NON-NLS-1$
                SOURCE.replace("acc[j] +=", "((acc[j])) +="), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("acc[j] +=", "acc[((j = 5))] +="), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("long[] acc =", "int limit = 6; long[] acc =") //$NON-NLS-1$ //$NON-NLS-2$
                    .replace("j < 6; ++j) { acc", "j < limit; ++j) { (limit) = 5; acc"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("long[] acc =", "int step = 1; long[] acc =") //$NON-NLS-1$ //$NON-NLS-2$
                    .replace("j < 6; ++j) { acc", "j < 6; j += step) { (step) = 2; acc"))) { //$NON-NLS-1$ //$NON-NLS-2$
            // These are valid Java programs, so refusal must come from source admission.
            try (var compiled = compile(mutation)) {
                compiled.loadClass("example.Reduction"); //$NON-NLS-1$
                assertTrue(analyze(mutation).proposal().isEmpty(), mutation);
            }
        }
    }

    @Test void chargesRepeatedIndexInspectionAndBoundsItsDepth() {
        String wide = SOURCE.replace("[6]", "[4096]").replace("< 6", "< 4096");
        var baseline = analyze(wide); assertTrue(baseline.proposal().isPresent(), baseline.reason());
        String index = "j"; for (int i = 0; i < 12; i++) index = "(" + index + " + 0)";
        String deep = wide.replace("a[j]", "a[" + index + "]");
        assertEquals("WORK_LIMIT", JavaScalarAccumulator.analyze(Map.of(UNIT, deep), UNIT, List.of(), 8,
            new OptimizationBudget(baseline.work() + 50_000, 20_000, 8, 30_000), JavaScalarAccumulator.CallerContract.STABLE_INPUTS_EXCLUSIVE_OUTPUT, null).reason());
    }

    @Test void checksVirtualGettersAgainstTheirExactRuntimeClass() throws Exception {
        String source = """
            package example;
            public class Reduction {
                public static class Row { final int[] values = new int[6]; int[] get() { return values; } }
                public static class Vec {
                    private final Row[] rows;
                    Vec(int n) { this.rows = new Row[n]; for(int i=0;i<n;i++) rows[i]=new Row(); }
                    Vec(java.lang.Void unused) { this.rows=null; }
                    Vec(boolean early) {
                        Row out=new Row(); java.util.Arrays.fill(out.values,17);
                        try { reduce(this,new Vec(2),out,2); }
                        catch(java.lang.NullPointerException failure) { partial=failure.getMessage()+java.util.Arrays.toString(out.values); }
                        this.rows=new Row[0];
                    }
                    Row get(int i) { return rows[i]; }
                    int length() { return rows.length; }
                }
                public static int calls;
                static String partial;
                public static class Observed extends Vec {
                    Observed(int n) { super(n); }
                    @Override Row get(int i) { calls++; return super.get(i); }
                }
                static void reduce(Vec left, Vec right, Row output, int count) {
                    long[] acc = new long[6];
                    for(int i=0;i<count;i++) {
                        int[] a=left.get(i).get(); int[] b=right.get(i).get();
                        for(int j=0;j<6;j++) { acc[j]+=(long)a[j]*b[j]; }
                    }
                    int[] out=output.get();
                    for(int j=0;j<6;j++) { out[j]=(int)acc[j]; }
                    java.util.Arrays.fill(acc,0L);
                }
                public static int run(int observed) {
                    calls=0; Vec a=observed==0?new Vec(2):new Observed(2); Vec b=new Vec(2);
                    Row out=new Row(); reduce(a,b,out,2); return calls;
                }
                public static String partialRun() { partial=null; new Vec(true); return partial; }
                public static String nullRun() {
                    Row out=new Row(); java.util.Arrays.fill(out.values,31);
                    try { reduce(new Vec((java.lang.Void)null),new Vec(2),out,2); return "unexpected"; }
                    catch(java.lang.NullPointerException failure) { return failure.getMessage()+java.util.Arrays.toString(out.values); }
                }
            }
            """;
        var result = analyze(source); var proposal = result.proposal().orElseThrow(() -> new AssertionError(result.reason()));
        String changed = proposal.sources().apply(Map.of(UNIT, source)).get(UNIT);
        try (var before = compile(source); var after = compile(changed)) {
            for (int value = 0; value < 2; value++) assertEquals(
                before.loadClass("example.Reduction").getMethod("run", int.class).invoke(null, value),
                after.loadClass("example.Reduction").getMethod("run", int.class).invoke(null, value));
            for (String operation : List.of("partialRun", "nullRun")) {
                Object original = before.loadClass("example.Reduction").getMethod(operation).invoke(null);
                assertNotNull(original); assertTrue(original.toString().contains("null"));
                assertEquals(original, after.loadClass("example.Reduction").getMethod(operation).invoke(null));
            }
        }
        assertTrue(changed.contains("catch (java.lang.NullPointerException"));
        assertTrue(analyze(source.replace("return rows[i];", "calls++; return rows[i];")).proposal().isEmpty());
        assertTrue(analyze(source.replace("final int[] values", "volatile int[] values")).proposal().isEmpty());
        String shadow = source + "class NullPointerException extends RuntimeException { private static final long serialVersionUID=1L; }";
        var shadowProposal = analyze(shadow).proposal().orElseThrow();
        try (var before = compile(shadow); var after = compile(shadowProposal.sources().apply(Map.of(UNIT, shadow)).get(UNIT))) {
            assertEquals(before.loadClass("example.Reduction").getMethod("nullRun").invoke(null),
                after.loadClass("example.Reduction").getMethod("nullRun").invoke(null));
        }
    }

    private static JavaScalarAccumulator.Analysis analyze(String source) {
        return JavaScalarAccumulator.analyze(Map.of(UNIT, source), UNIT, List.of(), 8, BUDGET,
            JavaScalarAccumulator.CallerContract.STABLE_INPUTS_EXCLUSIVE_OUTPUT, null);
    }
    private URLClassLoader compile(String source) throws Exception {
        Path root = Files.createTempDirectory(temporary, "compiled-");
        Path file = root.resolve(UNIT); Files.createDirectories(java.util.Objects.requireNonNull(file.getParent())); Files.writeString(file, source);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "8", "-Xlint:all,-options", "-Werror", "-d", root.toString(), file.toString()));
        return new URLClassLoader(new java.net.URL[] {root.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
    private static List<String> run(ClassLoader loader, int[][] originalA, int[][] originalB, int count, int mode) throws Exception {
        int[][] a = Arrays.stream(originalA).map(int[]::clone).toArray(int[][]::new);
        int[][] b = Arrays.stream(originalB).map(int[]::clone).toArray(int[][]::new);
        int[] output = new int[6]; Arrays.fill(output, 0x12345678);
        if (mode == 1) output = a[0];
        if (mode == 2) output = b[2];
        if (mode == 3) a[1] = null;
        if (mode == 4) b[2] = new int[3];
        if (mode == 5) output = new int[3];
        if (mode == 6) a = null;
        if (mode == 7) output = null;
        var result = new ArrayList<String>();
        try { loader.loadClass("example.Reduction").getMethod("run", int[][].class, int[][].class, int[].class, int.class).invoke(null, a, b, output, count); result.add("OK"); }
        catch (InvocationTargetException failure) { result.add(failure.getCause().getClass().getName()); }
        result.add(Arrays.toString(output)); result.add(Arrays.deepToString(a)); result.add(Arrays.deepToString(b)); return result;
    }
}
