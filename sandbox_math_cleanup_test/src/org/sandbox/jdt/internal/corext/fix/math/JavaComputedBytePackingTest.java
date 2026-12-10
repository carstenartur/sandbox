/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.*;
import org.eclipse.jface.text.Document;
import org.eclipse.text.edits.TextEdit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JavaComputedBytePackingTest {
    @TempDir Path directory;
    private static final String KERNEL = """
        class Arithmetic {
            static int multiply(int a, int b) {
                b &= 255;
                int high = (b << 4) & -(a & 16) ^ (b << 5) & -(a & 32)
                         ^ (b << 6) & -(a & 64) ^ (b << 7) & -(a & 128);
                int low = b & -(a & 1) ^ (b << 1) & -(a & 2)
                        ^ (b << 2) & -(a & 4) ^ (b << 3) & -(a & 8);
                int upper = high >>> 8;
                upper ^= upper << 1;
                upper ^= upper << 3;
                low ^= upper;
                int remaining = low >>> 8;
                low = (low ^ high) & 255;
                remaining ^= remaining << 1;
                remaining ^= remaining << 3;
                low ^= remaining;
                return low;
            }
        }
        """;
    private static final String SOURCE = """
        public class Sample {
            public static byte encode(byte[] output, int[] coefficients, int scalar, int upper, int lower, boolean shifted) {
                if (!shifted) { initialize(output, coefficients, scalar, upper, lower); return 0; }
                return shift(output, coefficients, scalar, upper, lower);
            }
            private static void initialize(byte[] output, int[] coefficients, int scalar, int upper, int lower) {
                for (int column = 0; column < upper - lower; column++) {
                    output[column] = (byte) Arithmetic.multiply(scalar, coefficients[column]);
                }
            }
            private static byte shift(byte[] output, int[] coefficients, int scalar, int upper, int lower) {
                byte previous = 0;
                for (int column = 0; column < upper - lower; column++) {
                    byte next = output[column];
                    output[column] = (byte) (previous ^ Arithmetic.multiply(scalar, coefficients[column]));
                    previous = next;
                }
                return previous;
            }
            public static void syndromes(int[] output, byte[] input, int rows, int count, int[][] coefficients) {
                for (int row = 0; row < 2 * rows; row++) {
                    int accumulator = output[row] ^ Unsigned.octet(input[0]);
                    for (int column = 1; column < count; column++) {
                        accumulator ^= Arithmetic.multiply(Unsigned.octet(input[column]), coefficients[row][column - 1]);
                    }
                    output[row] = accumulator;
                }
            }
        }
        class Unsigned { static int octet(int value) { return value & 255; } }
        """;

    private static final String PACKED = """
        public static long across(int scalar, long word) {
            final long lanes = 0x0101010101010101L;
            int s0 = scalar & 255;
            int s1 = twice(s0), s2 = twice(s1), s3 = twice(s2), s4 = twice(s3);
            int s5 = twice(s4), s6 = twice(s5), s7 = twice(s6);
            return (word & lanes) * s0 ^ ((word >>> 1) & lanes) * s1 ^ ((word >>> 2) & lanes) * s2
                ^ ((word >>> 3) & lanes) * s3 ^ ((word >>> 4) & lanes) * s4 ^ ((word >>> 5) & lanes) * s5
                ^ ((word >>> 6) & lanes) * s6 ^ ((word >>> 7) & lanes) * s7;
        }
        private static int twice(int value) { return (value << 1) ^ (-(value >>> 7) & 0x11b); }
        """;

    @Test void allLaneTailsAndShiftDependenciesUseOrdinaryApplyAndUndo() throws Exception {
        Files.writeString(directory.resolve("Arithmetic.java"), KERNEL);
        var result = analyze(SOURCE, true);
        assertEquals(1, result.evidence().stream().filter(JavaComputedBytePacking::isRegion).count(), result.diagnostics().toString());
        var document = new Document(SOURCE); var undo = result.newEdit().apply(document, TextEdit.CREATE_UNDO);
        String generated = document.get();
        try (var before = compile("old", SOURCE); var after = compile("new", generated)) {
            var old = before.loadClass("Sample").getMethod("encode", byte[].class, int[].class, int.class, int.class, int.class, boolean.class);
            var optimized = after.loadClass("Sample").getMethod("encode", byte[].class, int[].class, int.class, int.class, int.class, boolean.class);
            for (int count : new int[] {-1, 0, 1, 7, 8, 9, 15, 16, 30, 31, 32, 58}) {
                int[] coefficients = new int[Math.max(0, count)];
                for (int j = 0; j < coefficients.length; j++) coefficients[j] = j * 377 - 123;
                for (int scalar : new int[] {-1, 0, 1, 128, 255, 256, Integer.MIN_VALUE, Integer.MAX_VALUE}) for (boolean shifted : new boolean[] {false, true}) {
                    for (byte[] input : new byte[][] {null, {}, new byte[3], bytes(Math.max(0, count) + 2)}) {
                        byte[] a = input == null ? null : input.clone(), b = input == null ? null : input.clone();
                        assertEquals(invoke(old, a, coefficients, scalar, count + 1, 1, shifted), invoke(optimized, b, coefficients, scalar, count + 1, 1, shifted));
                        assertArrayEquals(a, b);
                    }
                }
            }
            var ordinary = before.loadClass("Sample").getMethod("syndromes", int[].class, byte[].class, int.class, int.class, int[][].class);
            var packed = after.loadClass("Sample").getMethod("syndromes", int[].class, byte[].class, int.class, int.class, int[][].class);
            for (int rows : new int[] {0, 1, 3, 4, 5, 15, 16, 29}) for (int columns : new int[] {0, 1, 7, 8, 46, 56, 90}) {
                int[][] matrix = new int[2 * rows][Math.max(0, columns - 1)];
                for (int i = 0; i < matrix.length; i++) for (int j = 0; j < matrix[i].length; j++) matrix[i][j] = i * 367 + j * 61;
                int[] a = new int[2 * rows + 1]; Arrays.fill(a, 0x7fffab9c); int[] b = a.clone();
                assertEquals(invoke(ordinary, a, bytes(columns), rows, columns, matrix), invoke(packed, b, bytes(columns), rows, columns, matrix));
                assertArrayEquals(a, b);
            }
            // An output aliased into the read matrix must execute the exact original path.
            int[] a = new int[8], b = new int[8]; Arrays.fill(a, 37); Arrays.fill(b, 37);
            int[][] left = new int[8][8], right = new int[8][8]; left[6] = a; right[6] = b;
            assertEquals(invoke(ordinary, a, bytes(8), 4, 8, left), invoke(packed, b, bytes(8), 4, 8, right));
            assertArrayEquals(a, b);
            for (int rows : new int[] {0, 4, Integer.MIN_VALUE, Integer.MAX_VALUE})
                for (int columns : new int[] {-1, 0, 8, Integer.MAX_VALUE})
                    for (int[][] matrix : new int[][][] {null, new int[0][], new int[8][], new int[8][3]})
                        for (byte[] input : new byte[][] {null, {}, bytes(8)}) {
                            int[] first = new int[8], second = new int[8]; Arrays.fill(first, -93); Arrays.fill(second, -93);
                            assertEquals(invoke(ordinary, first, input, rows, columns, matrix), invoke(packed, second, input, rows, columns, matrix));
                            assertArrayEquals(first, second);
                        }
            for (int[] coefficients : new int[][] {null, new int[3]}) for (boolean shifted : new boolean[] {false, true}) {
                byte[] first = bytes(9), second = first.clone();
                assertEquals(invoke(old, first, coefficients, 255, 9, 0, shifted), invoke(optimized, second, coefficients, 255, 9, 0, shifted));
                assertArrayEquals(first, second);
            }
        }
        undo.apply(document); assertEquals(SOURCE, document.get());
        assertFalse(analyze(generated, true).evidence().stream().anyMatch(JavaComputedBytePacking::isRegion));
        Files.writeString(directory.resolve("Arithmetic.java"), KERNEL.replace("upper << 3", "upper << 2"));
        assertThrows(IllegalArgumentException.class, result::newEdit);
    }

    @Test void unprovedKernelsEffectsUnmaskedArgumentsAndMissingConsentReject() throws Exception {
        for (String invalid : List.of(KERNEL.replace("upper << 3", "upper << 2"),
                KERNEL.replace("return low", "System.nanoTime(); return low"),
                KERNEL.replace("b &= 255;", "b ^= 255;"),
                KERNEL.replace("class Arithmetic {", "class Arithmetic { static void other() { assert System.nanoTime() > 0; }"),
                KERNEL.replace("class Arithmetic {", "interface Initializer { Object VALUE = new Object(); default void run() {} } class Arithmetic implements Initializer {"),
                KERNEL.replace("class Arithmetic {", "class Arithmetic { static { System.nanoTime(); }"))) {
            Files.writeString(directory.resolve("Arithmetic.java"), invalid);
            assertFalse(analyze(SOURCE, true).evidence().stream().anyMatch(JavaComputedBytePacking::isRegion));
        }
        Files.writeString(directory.resolve("Arithmetic.java"), KERNEL);
        assertFalse(analyze(SOURCE, false).evidence().stream().anyMatch(JavaComputedBytePacking::isRegion));
    }

    @Test void independentlyChecksEmittedLaneMasksAndReusesRenamedProvedSourceOnly() throws Exception {
        Files.writeString(directory.resolve("Arithmetic.java"), KERNEL);
        var result = analyze(SOURCE, true); var document = new Document(SOURCE); result.newEdit().apply(document);
        var field = de.regelsuche.sdk.optimization.iteration.BinaryFieldSdk.prepare(0x11b,
            new de.regelsuche.math.algorithms.iteration.IterationLimits(100_000, 32, 5000), () -> false).verified().orElseThrow();
        String generated = document.get();
        for (String invalid : List.of(generated.replace("0x0101010101010101L) * s1", "0x0101010101010102L) * s1"),
                generated.replace("int s0 = scalar & 255", "int s0 = scalar & 254"),
                generated.replace("s1 >>> 7", "s1 >>> 6"), generated.replace("* s7", "* s6"))) {
            assertNotEquals(generated, invalid);
            var ast = parse(invalid);
            var type = (TypeDeclaration) ast.types().getFirst();
            var method = Arrays.stream(type.getMethods()).filter(value -> value.getName().getIdentifier().equals("mathPackedByteProduct")).findFirst().orElseThrow();
            assertFalse(JavaPackedByteKernel.verify(ast, method, field, new JavaValueSourceSummary.Work(40_000_000, options(true), () -> false)));
        }
        String available = KERNEL.substring(0, KERNEL.lastIndexOf('}')) + PACKED + "}";
        available = available.replace("class Arithmetic", "public class Arithmetic");
        Files.writeString(directory.resolve("Arithmetic.java"), available);
        var reused = analyze(SOURCE, true); var next = new Document(SOURCE); reused.newEdit().apply(next);
        assertTrue(next.get().contains("Arithmetic.across("));
        assertFalse(next.get().contains("private static long mathPackedByteProduct"));
        Files.writeString(directory.resolve("Arithmetic.java"), available.replace("value >>> 7", "value >>> 6"));
        var rejected = analyze(SOURCE, true); var fallback = new Document(SOURCE); rejected.newEdit().apply(fallback);
        assertFalse(fallback.get().contains("Arithmetic.across("));
        assertTrue(fallback.get().contains("private static long mathPackedByteProduct"));
    }

    @Test void completeReplayRejectsChangedScheduleBoundsAliasChecksAndCarries() throws Exception {
        Files.writeString(directory.resolve("Arithmetic.java"), KERNEL);
        var result = analyze(SOURCE, true); var document = new Document(SOURCE); result.newEdit().apply(document);
        var region = result.evidence().stream().filter(JavaComputedBytePacking::isRegion).findFirst().orElseThrow();
        replay(document.get(), region);
        for (String invalid : List.of(document.get().replace(" += 8", " += 7"), document.get().replace(" <= output.length", " >= output.length"),
                document.get().replace("] != output", "] == output"), document.get().replace("Old7;", "Old6;"))) {
            assertNotEquals(document.get(), invalid);
            String replacement = invalid.substring(region.offset(), region.offset() + region.replacement().length() + invalid.length() - document.getLength());
            var old = region.sourcePlan();
            var plan = new JavaSourceRewritePlan(old.unitName(), old.sourceSha256(), old.sourceLength(), old.start(), old.length(),
                old.nodes(), old.pinned(), old.occurrenceOrigins(), List.of(new JavaSourceRewritePlan.Change(region.offset(), region.length(), JavaComputationTask.hash(region.original()), replacement)));
            var mutated = new MathematicalAnalysis.VerifiedRegion(region.offset(), region.length(), region.proof(), null, region.original(), replacement, null, plan);
            assertThrows(IllegalArgumentException.class, () -> replay(invalid, mutated));
        }
    }

    @Test void rejectsMutableLoopControlsAndParenthesizedStores() throws Exception {
        Files.writeString(directory.resolve("Arithmetic.java"), KERNEL); //$NON-NLS-1$
        String seed = "public class Sample {\n" + SOURCE.substring(SOURCE.indexOf("private static void initialize"), //$NON-NLS-1$ //$NON-NLS-2$
            SOURCE.indexOf("private static byte shift")) + "}\n"; //$NON-NLS-1$ //$NON-NLS-2$
        seed = seed.replace("private static void initialize", "public static void initialize"); //$NON-NLS-1$ //$NON-NLS-2$
        var positive = analyze(seed, true);
        assertTrue(positive.evidence().stream().anyMatch(JavaComputedBytePacking::isRegion), positive.diagnostics().toString());
        int fixture = 0;
        for (String invalid : List.of(
                seed.replace("output[column] =", "(upper) = 0; output[column] ="), //$NON-NLS-1$ //$NON-NLS-2$
                seed.replace("output[column] =", "(column) = upper; output[column] ="), //$NON-NLS-1$ //$NON-NLS-2$
                seed.replace("output[column] =", "((output[column])) ="), //$NON-NLS-1$ //$NON-NLS-2$
                seed.replace("output[column] =", "output[(column = 1)] ="))) { //$NON-NLS-1$ //$NON-NLS-2$
            try (var compiled = compile("loop-control-" + fixture++, invalid)) { //$NON-NLS-1$
                compiled.loadClass("Sample"); //$NON-NLS-1$
                assertFalse(analyze(invalid, true).evidence().stream().anyMatch(JavaComputedBytePacking::isRegion));
            }
        }
    }

    @Test void foldedConstantsCannotHideEffectfulReceiverEvaluation() throws Exception {
        String scalar = KERNEL.replace("class Arithmetic {", //$NON-NLS-1$
                "class Arithmetic { static final int MASK = 255; static Arithmetic receiver() { throw new IllegalStateException(); }") //$NON-NLS-1$
            .replace("static int multiply", "@SuppressWarnings(\"static\") static int multiply") //$NON-NLS-1$ //$NON-NLS-2$
            .replace("b &= 255;", "b &= receiver().MASK;"); //$NON-NLS-1$ //$NON-NLS-2$
        Files.writeString(directory.resolve("Arithmetic.java"), scalar); //$NON-NLS-1$
        try (var compiled = compile("scalar-receiver", SOURCE)) { //$NON-NLS-1$
            compiled.loadClass("Sample"); //$NON-NLS-1$
            assertFalse(analyze(SOURCE, true).evidence().stream().anyMatch(JavaComputedBytePacking::isRegion));
        }
        String packed = PACKED.replace("public static long across", "@SuppressWarnings(\"static\") public static long across") //$NON-NLS-1$ //$NON-NLS-2$
            .replace("final long lanes = 0x0101010101010101L;", "final long lanes = receiver().LANES;"); //$NON-NLS-1$ //$NON-NLS-2$
        String available = (KERNEL.substring(0, KERNEL.lastIndexOf('}')) + packed
            + "static final long LANES = 0x0101010101010101L; static Arithmetic receiver() { throw new IllegalStateException(); }}") //$NON-NLS-1$
            .replace("class Arithmetic", "public class Arithmetic"); //$NON-NLS-1$ //$NON-NLS-2$
        Files.writeString(directory.resolve("Arithmetic.java"), available); //$NON-NLS-1$
        try (var compiled = compile("packed-receiver", SOURCE)) { //$NON-NLS-1$
            compiled.loadClass("Sample"); //$NON-NLS-1$
            var result = analyze(SOURCE, true); var generated = new Document(SOURCE); result.newEdit().apply(generated);
            assertFalse(generated.get().contains("Arithmetic.across(")); //$NON-NLS-1$
            assertTrue(generated.get().contains("private static long mathPackedByteProduct")); //$NON-NLS-1$
        }
    }

    private void replay(String source, MathematicalAnalysis.VerifiedRegion region) {
        var original = parse(SOURCE); var after = parse(source);
        var compiler = new HashMap<String, String>(); JavaCore.setComplianceOptions("17", compiler);
        var environment = new MathematicalAnalysis.SourceEnvironment("Sample.java", List.of(), List.of(directory.toString()), List.of(), compiler);
        var work = new JavaValueSourceSummary.Work(40_000_000, options(true), () -> false);
        try (var context = JavaSourceContext.open(original, SOURCE, environment, null, options(true))) {
            assertNotNull(context); JavaSourceContext.valueWork(original, work);
            JavaComputedBytePacking.verifyCombined(original, SOURCE, after, source, region,
                List.of(new MathematicalAnalysis.Replacement(region.offset(), region.length(), region.replacement(), "packing")), options(true), work);
        }
    }

    private static byte[] bytes(int count) { byte[] result = new byte[count]; for (int i = 0; i < count; i++) result[i] = (byte) (i * 43); return result; }
    private static Object invoke(java.lang.reflect.Method method, Object... arguments) throws Exception {
        try { return method.invoke(null, arguments); }
        catch (InvocationTargetException failure) { return failure.getCause().getClass().getName(); }
    }
    private MathematicalAnalysis.Analysis analyze(String source, boolean enabled) {
        var ast = parse(source);
        var compiler = new HashMap<String, String>(); JavaCore.setComplianceOptions("17", compiler);
        return MathematicalAnalysis.analyze(ast, source, options(enabled), null, -1, 0,
            new MathematicalAnalysis.SourceEnvironment("Sample.java", List.of(), List.of(directory.toString()), List.of(), compiler));
    }
    private CompilationUnit parse(String source) {
        var compiler = new HashMap<String, String>(); JavaCore.setComplianceOptions("17", compiler);
        var parser = ASTParser.newParser(AST.getJLSLatest());
        parser.setEnvironment(new String[0], new String[] {directory.toString()}, null, true);
        parser.setUnitName("Sample.java"); parser.setCompilerOptions(compiler); parser.setSource(source.toCharArray()); parser.setResolveBindings(true);
        var ast = (CompilationUnit) parser.createAST(null);
        assertTrue(Arrays.stream(ast.getProblems()).noneMatch(problem -> problem.isError()), () -> Arrays.toString(ast.getProblems()));
        return ast;
    }
    private static MathCleanUpOptions options(boolean enabled) {
        return MathCleanUpOptions.parse(Map.of(MathCleanUpOptions.CLEANUP, "true", MathCleanUpOptions.KINDS, "BYTE,INT,LONG",
            MathCleanUpOptions.COMPUTED_BYTE_PACKING, Boolean.toString(enabled), MathCleanUpOptions.WORK_BUDGET, "40000000",
            MathCleanUpOptions.MAX_STATES, "20000", MathCleanUpOptions.TIMEOUT_SECONDS, "30"), 17);
    }
    private URLClassLoader compile(String name, String source) throws Exception {
        Path target = Files.createDirectory(directory.resolve(name)); Path file = Files.writeString(target.resolve("Sample.java"), source);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "8", "-Xlint:all,-options", "-Werror", "-d", target.toString(), file.toString(), directory.resolve("Arithmetic.java").toString()));
        return new URLClassLoader(new URL[] {target.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
}
