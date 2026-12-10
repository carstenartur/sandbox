/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Random;
import java.util.Set;
import javax.tools.ToolProvider;
import org.eclipse.jface.text.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import de.regelsuche.sdk.optimization.NumericKind;
import de.regelsuche.sdk.optimization.OptimizationGoal;
import de.regelsuche.sdk.optimization.SafetyProfile;
import de.regelsuche.ast.iteration.TableXorReduction.Axis;
import de.regelsuche.ast.iteration.TableXorReduction.Storage;

class JavaPackedTableOutputsTest {
    @TempDir Path temporary;
    private static final String SOURCE = """
        public class Sample {
          public static void apply(byte[][] cells, byte[][] c, byte[][] x, byte[][] y, int m, int n, int from, int size) {
            for (int j = 0; j < m; j++) {
              byte[] out = y[j];
              byte[] co = c[j];
              for (int q = from; q < from + size; ++q) {
                int sum = 0;
                for (int k = 0; k < n; ++k) {
                  byte[] data = x[k];
                  byte[] row = cells[co[k] & 255];
                  sum ^= row[data[q] & 255];
                }
                out[q] = (byte) sum;
              }
            }
          }
        }
        """;
    private static final String CANONICAL = """
        public class Sample {
          public static void apply(byte[][] cells, byte[][] c, byte[][] x, byte[][] y, int m, int n, int from, int size) {
            {
              int k = 0;
              byte[] data = x[k];
              for (int j = 0; j < m; ++j) {
                byte[] out = y[j];
                byte[] co = c[j];
                byte[] row = cells[co[k] & 255];
                for (int q = from; q < from + size; ++q) {
                  out[q] = row[data[q] & 255];
                }
              }
            }
            for (int k = 1; k < n; ++k) {
              byte[] data = x[k];
              for (int j = 0; j < m; ++j) {
                byte[] out = y[j];
                byte[] co = c[j];
                byte[] row = cells[co[k] & 255];
                for (int q = from; q < from + size; ++q) {
                  out[q] ^= row[data[q] & 255];
                }
              }
            }
          }
        }
        """;
    private static MathCleanUpOptions options() {
        var base = new MathCleanUpOptions(true, Set.of(NumericKind.BYTE, NumericKind.INT), SafetyProfile.PRESERVE_JAVA,
                OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 2_000_000, 20_000, false, 17, List.of());
        var map = new HashMap<>(base.toMap());
        map.put(MathCleanUpOptions.TABLE_LOOP_INTERCHANGE, "true");
        map.put(MathCleanUpOptions.PACKED_TABLE_OUTPUTS, "true");
        return MathCleanUpOptions.parse(map, 17);
    }
    private static MathematicalAnalysis.Analysis analyze(String source) {
        return MathematicalAnalysis.analyze(JavaArrayStoreTest.parse(source), source, options(), null, -1, 0);
    }
    private static String apply() throws Exception {
        return apply(SOURCE);
    }
    private static String apply(String source) throws Exception {
        var result = analyze(source);
        assertEquals(1, result.evidence().stream().filter(e -> e.tableLoopInterchange() != null
                && e.tableLoopInterchange().packing() != null).count(), result.diagnostics().toString());
        var document = new Document(source);
        var undo = result.newEdit().apply(document);
        String generated = document.get();
        assertTrue(generated.contains("int[][] packed = new int[inputCount][256]"));
        assertTrue(analyze(generated).replacements().isEmpty());
        undo.apply(document);
        assertEquals(source, document.get());
        return generated;
    }

    @Test void alreadyContiguousSourcePacksThroughNormalApplyAndRemainsStable() throws Exception {
        var analysis = analyze(CANONICAL);
        var evidence = analysis.evidence().stream().filter(e -> e.tableLoopInterchange() != null)
                .findFirst().orElseThrow(() -> new AssertionError(analysis.diagnostics())).tableLoopInterchange();
        assertEquals(Storage.FIRST_STORE_THEN_XOR, evidence.source().storage());
        assertEquals(List.of(Axis.INPUT, Axis.OUTPUT, Axis.POSITION), evidence.source().loopOrder());
        assertNull(evidence.plan(), "There is no axis change to certify");
        assertNotNull(evidence.packing());
        try (var before = compile(CANONICAL, "canonical-before"); var after = compile(apply(CANONICAL), "canonical-after")) {
            for (int inputs : new int[]{1, 4}) for (int outputs : new int[]{2, 4, 5})
                for (int count : new int[]{0, 13, 4096, 4097, 4609})
                    compare(method(before), method(after), Buffers.create(inputs, outputs, 4620),
                            Buffers.create(inputs, outputs, 4620), outputs, inputs, 3, count);
            compare(method(before), method(after), Buffers.create(256, 4, 4110), Buffers.create(256, 4, 4110),
                    4, 256, 3, 4096);
        }
    }

    @Test void inlinedCanonicalPackingAndItsContiguousFallbackAreIdempotent() throws Exception {
        var found = analyze(CANONICAL).evidence().stream().filter(e -> e.tableLoopInterchange() != null).findFirst().orElseThrow();
        // Selection excludes the insertion point after the method, so the emitter must inline.
        var selected = MathematicalAnalysis.analyze(JavaArrayStoreTest.parse(CANONICAL), CANONICAL,
                options(), null, found.offset(), found.length());
        var receipt = selected.evidence().stream().filter(e -> e.tableLoopInterchange() != null).findFirst().orElseThrow();
        assertNull(receipt.tableLoopInterchange().kernel());
        var document = new Document(CANONICAL);
        var undo = selected.newEdit().apply(document);
        String generated = document.get();
        assertTrue(generated.contains("int[][] packed = new int[n][256]"));
        assertTrue(analyze(generated).replacements().isEmpty(), "Neither original nor generated contiguous fallback is rewritten again");
        undo.apply(document);
        assertEquals(CANONICAL, document.get());
        try (var before = compile(CANONICAL, "inline-before"); var after = compile(generated, "inline-after")) {
            for (int count : new int[]{13, 4097}) compare(method(before), method(after), Buffers.create(4, 4, 4110),
                    Buffers.create(4, 4, 4110), 4, 4, 3, count);
        }
    }

    @Test void missingInterchangeCertificateRequiresCanonicalSourceAndItsOwnPackingProof() {
        var canonical = analyze(CANONICAL).evidence().stream().filter(e -> e.tableLoopInterchange() != null)
                .findFirst().orElseThrow().tableLoopInterchange();
        var changedOrder = analyze(SOURCE).evidence().stream().filter(e -> e.tableLoopInterchange() != null)
                .findFirst().orElseThrow().tableLoopInterchange();
        assertThrows(IllegalArgumentException.class,
                () -> new JavaTableLoopInterchange.Evidence(canonical.source(), null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new JavaTableLoopInterchange.Evidence(changedOrder.source(), null, null, changedOrder.packing()));
        assertThrows(IllegalArgumentException.class,
                () -> new JavaTableLoopInterchange.Evidence(canonical.source(), null, null, changedOrder.packing()));
        var values = new HashMap<>(options().toMap());
        values.put(MathCleanUpOptions.PACKED_TABLE_OUTPUTS, "false");
        var nonpacked = MathematicalAnalysis.analyze(JavaArrayStoreTest.parse(CANONICAL), CANONICAL,
                MathCleanUpOptions.parse(values, 17), null, -1, 0);
        assertTrue(nonpacked.evidence().stream().noneMatch(e -> e.tableLoopInterchange() != null));
    }

    @Test void arbitraryMutableTablesMatchThroughDimensionAndBlockTails() throws Exception {
        try (var before = compile(SOURCE, "before"); var after = compile(apply(), "after")) {
            Method original = method(before), generated = method(after);
            for (int inputs : new int[]{1, 4}) for (int outputs = 1; outputs <= 5; outputs++)
                for (int count : new int[]{0, 13, 4095, 4096, 4097, 4609}) {
                    var left = Buffers.create(inputs, outputs, 4620);
                    var right = Buffers.create(inputs, outputs, 4620);
                    compare(original, generated, left, right, outputs, inputs, 3, count);
                    // A fresh table preparation on each call must see arbitrary table mutations.
                    left.table()[7][11] ^= 93;
                    right.table()[7][11] ^= 93;
                    left.coefficients()[0][0] = right.coefficients()[0][0] = 7;
                    left.inputs()[0][3] = right.inputs()[0][3] = 11;
                    compare(original, generated, left, right, outputs, inputs, 3, count);
                }
            compare(original, generated, Buffers.create(257, 4, 4110), Buffers.create(257, 4, 4110), 4, 257, 3, 4096);
        }
    }

    @Test void invalidBoundsAndAliasingRetainOriginalExceptionsAndPartialWrites() throws Exception {
        try (var before = compile(SOURCE, "before"); var after = compile(apply(), "after")) {
            Method original = method(before), generated = method(after);
            for (int shape = 0; shape < 7; shape++) {
                var left = Buffers.create(4, 4, 4110);
                var right = Buffers.create(4, 4, 4110);
                for (var buffers : List.of(left, right)) switch (shape) {
                    case 0 -> buffers.outputs()[1] = buffers.outputs()[0];
                    case 1 -> buffers.outputs()[0] = buffers.inputs()[2];
                    case 2 -> buffers.outputs()[0] = buffers.coefficients()[1];
                    case 3 -> buffers.outputs()[0] = buffers.table()[7];
                    case 4 -> buffers.inputs()[3] = null;
                    case 5 -> buffers.inputs()[3] = Arrays.copyOf(buffers.inputs()[3], 8);
                    case 6 -> buffers.table()[7] = new byte[8];
                    default -> throw new AssertionError();
                }
                compare(original, generated, left, right, 4, 4, 3, 4096);
            }
            for (int[] bounds : new int[][]{{4, 0, 3, 4096}, {0, 4, 3, 4096}, {4, 4, -1, 4096},
                    {4, 4, Integer.MAX_VALUE, 1}, {4, 4, 3, Integer.MIN_VALUE}, {4, 4, 3, 5000}})
                compare(original, generated, Buffers.create(4, 4, 4110), Buffers.create(4, 4, 4110),
                        bounds[0], bounds[1], bounds[2], bounds[3]);
        }
    }

    @Test void replayRejectsModifiedPackingExtractionAndResourceBounds() throws Exception {
        var result = analyze(SOURCE);
        var receipt = result.evidence().stream().filter(e -> e.tableLoopInterchange() != null).findFirst().orElseThrow();
        String generated = apply();
        for (var change : List.of(List.of("outputCount <= 4", "outputCount <= 5"),
                List.of("inputCount <= 256", "inputCount <= 257"), List.of("packRow[packV] & 255", "packRow[packV] & 127"),
                List.of("8 * packO", "7 * packO"), List.of("packedBlock[blockP] ^=", "packedBlock[blockP] |="),
                List.of("blockFrom += blockSize", "blockFrom += 512"))) {
            String changed = generated.replace(change.getFirst(), change.getLast());
            assertNotEquals(generated, changed);
            assertThrows(IllegalArgumentException.class, () -> JavaTableLoopInterchange.replay(JavaArrayStoreTest.parse(SOURCE),
                    JavaArrayStoreTest.parse(changed), receipt.tableLoopInterchange(), receipt.offset(), receipt.replacement().length(),
                    new JavaValueSourceSummary.Work(options().workBudget(), options(), () -> false)), change.toString());
        }
    }

    private URLClassLoader compile(String source, String folder) throws Exception {
        Path directory = Files.createDirectories(temporary.resolve(folder));
        Path file = directory.resolve("Sample.java");
        Files.writeString(file, source, StandardCharsets.UTF_8);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "--release", "17", "-Xlint:all", "-Werror", "-d", directory.toString(), file.toString()));
        return new URLClassLoader(new URL[]{directory.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
    private static Method method(ClassLoader loader) throws ReflectiveOperationException {
        return loader.loadClass("Sample").getMethod("apply", byte[][].class, byte[][].class, byte[][].class, byte[][].class,
                int.class, int.class, int.class, int.class);
    }
    private record Buffers(byte[][] table, byte[][] coefficients, byte[][] inputs, byte[][] outputs) {
        static Buffers create(int inputs, int outputs, int length) {
            var value = new Buffers(new byte[256][256], new byte[outputs][inputs], new byte[inputs][length], new byte[outputs][length]);
            var random = new Random(85473);
            for (byte[][] matrix : new byte[][][]{value.table(), value.coefficients(), value.inputs(), value.outputs()})
                for (byte[] row : matrix) random.nextBytes(row);
            return value;
        }
    }
    private static Class<?> invoke(Method method, Buffers data, int outputs, int inputs, int from, int count) throws ReflectiveOperationException {
        try { method.invoke(null, data.table(), data.coefficients(), data.inputs(), data.outputs(), outputs, inputs, from, count); return null; }
        catch (InvocationTargetException failure) { return failure.getCause().getClass(); }
    }
    private static void compare(Method original, Method generated, Buffers left, Buffers right,
            int outputs, int inputs, int from, int count) throws ReflectiveOperationException {
        assertEquals(invoke(original, left, outputs, inputs, from, count), invoke(generated, right, outputs, inputs, from, count));
        assertTrue(Arrays.deepEquals(left.outputs(), right.outputs()), "output bytes and partial writes");
        assertTrue(Arrays.deepEquals(left.inputs(), right.inputs()), "input bytes and aliases");
        assertTrue(Arrays.deepEquals(left.coefficients(), right.coefficients()), "coefficient bytes and aliases");
        assertTrue(Arrays.deepEquals(left.table(), right.table()), "mutable table bytes and aliases");
    }
}
