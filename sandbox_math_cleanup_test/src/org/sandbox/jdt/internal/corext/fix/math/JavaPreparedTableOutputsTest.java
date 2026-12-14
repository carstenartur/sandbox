/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import javax.tools.ToolProvider;
import org.eclipse.jface.text.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import de.regelsuche.sdk.optimization.NumericKind;
import de.regelsuche.sdk.optimization.OptimizationGoal;
import de.regelsuche.sdk.optimization.SafetyProfile;

class JavaPreparedTableOutputsTest {
    @TempDir Path temporary;
    private static final String KEY = "cleanup.mathematics.reusePackedTablePlan";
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
    private static MathCleanUpOptions options(int target) {
        var base = new MathCleanUpOptions(true, Set.of(NumericKind.BYTE, NumericKind.INT), SafetyProfile.PRESERVE_JAVA,
                OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 4_000_000, 20_000, false, target, List.of());
        var map = new HashMap<>(base.toMap());
        map.put(MathCleanUpOptions.TABLE_LOOP_INTERCHANGE, "true");
        map.put(MathCleanUpOptions.PACKED_TABLE_OUTPUTS, "true");
        map.put(KEY, "true");
        return MathCleanUpOptions.parse(map, target);
    }
    private static MathematicalAnalysis.Analysis analyze(String source, int target) {
        var compiler = org.sandbox.jdt.math.tests.StrictCompilerOptions.options(target);
        var environment = new MathematicalAnalysis.SourceEnvironment("Sample.java", List.of(), List.of(), List.of(), compiler);
        var ast = MathematicalAnalysis.parseSource(JavaArrayStoreTest.parse(source), source, compiler, target, null, environment);
        return MathematicalAnalysis.analyze(ast, source, options(target), null, -1, 0, environment);
    }
    private static String apply(int target) throws Exception {
        return apply(SOURCE, target);
    }
    private static String apply(String source, int target) throws Exception {
        var result = analyze(source, target);
        assertEquals(1, result.evidence().stream().filter(e -> e.tableLoopInterchange() != null).count(), result.diagnostics().toString());
        var document = new Document(source);
        var undo = result.newEdit().apply(document);
        String generated = document.get();
        assertTrue(generated.contains("private static volatile"), generated);
        assertTrue(analyze(generated, target).replacements().isEmpty(), "Repeated Apply is stable");
        undo.apply(document);
        assertEquals(source, document.get());
        return generated;
    }

    @Test void reuseRequiresExplicitPackingConsentAndRoundTrips() {
        assertEquals("false", MathCleanUpOptions.defaults(17).toMap().get(KEY));
        var selected = options(17);
        assertEquals(selected, MathCleanUpOptions.parse(selected.toMap(), 17));
        assertEquals("true", selected.withValueRuntime(MathCleanUpOptions.ValueRuntime.UNSPECIFIED).toMap().get(KEY));
        var disabled = new HashMap<>(selected.toMap());
        disabled.put(MathCleanUpOptions.PACKED_TABLE_OUTPUTS, "false");
        assertThrows(IllegalArgumentException.class, () -> MathCleanUpOptions.parse(disabled, 17));
    }

    @Test void equalContentReusesButSelectedMutationsRebuildWithoutRetainingCallerArrays() throws Exception {
        for (int target : new int[]{8, 17}) try (var before = compile(SOURCE, "before" + target, target);
                var after = compile(apply(target), "after" + target, target)) {
            var original = method(before); var generated = method(after); var cache = cache(after);
            assertNull(cache.get(null));
            var left = Buffers.create(4, 4, 4620, 7); var right = Buffers.create(4, 4, 4620, 7);
            compare(original, generated, left, right, 4, 4, 3, 4095);
            assertNull(cache.get(null), "Short calls do not prepare or retain a plan");
            compare(original, generated, left, right, 4, 4, 3, 4609);
            Object first = cache.get(null);
            assertNotNull(first);
            assertNoCallerArrays(first, right);
            left = Buffers.create(4, 4, 4620, 7); right = Buffers.create(4, 4, 4620, 7);
            compare(original, generated, left, right, 4, 4, 3, 4097);
            assertSame(first, cache.get(null), "Different identities with equal contents reuse the immutable snapshot");
            for (var buffers : List.of(left, right)) {
                buffers.table()[256][0] ^= 17;
                buffers.table()[buffers.coefficients()[0][0] & 255][259] ^= 13;
                buffers.inputs()[0][3] ^= 61;
            }
            compare(original, generated, left, right, 4, 4, 3, 4096);
            assertSame(first, cache.get(null), "Unused rows, row suffixes and input bytes are not plan contents");
            left.coefficients()[0][0] ^= 93; right.coefficients()[0][0] ^= 93;
            compare(original, generated, left, right, 4, 4, 3, 4096);
            Object second = cache.get(null);
            assertNotSame(first, second);
            int row = right.coefficients()[0][0] & 255;
            left.table()[row][11] ^= 51; right.table()[row][11] ^= 51;
            left.inputs()[0][3] = right.inputs()[0][3] = 11;
            compare(original, generated, left, right, 4, 4, 3, 4096);
            assertNotSame(second, cache.get(null));
            assertNoCallerArrays(cache.get(null), right);
            compare(original, generated, Buffers.create(256, 2, 4110, 8), Buffers.create(256, 2, 4110, 8), 2, 256, 3, 4096);
            Object maximum = cache.get(null);
            compare(original, generated, Buffers.create(257, 4, 4110, 9), Buffers.create(257, 4, 4110, 9), 4, 257, 3, 4096);
            assertSame(maximum, cache.get(null), "Unsupported geometry uses the contiguous path");
        }
    }

    @Test void warmedCachePreservesFallbackExceptionsAndPartialWrites() throws Exception {
        try (var before = compile(SOURCE, "fallback-before", 17); var after = compile(apply(17), "fallback-after", 17)) {
            var original = method(before); var generated = method(after);
            compare(original, generated, Buffers.create(4, 4, 4110, 5), Buffers.create(4, 4, 4110, 5), 4, 4, 3, 4096);
            Object plan = cache(after).get(null);
            for (int shape = 0; shape < 7; shape++) {
                var left = Buffers.create(4, 4, 4110, 5); var right = Buffers.create(4, 4, 4110, 5);
                for (var buffers : List.of(left, right)) switch (shape) {
                    case 0 -> buffers.outputs()[1] = buffers.outputs()[0];
                    case 1 -> buffers.outputs()[0] = buffers.inputs()[2];
                    case 2 -> buffers.outputs()[0] = buffers.coefficients()[1];
                    case 3 -> buffers.outputs()[0] = buffers.table()[buffers.coefficients()[0][0] & 255];
                    case 4 -> buffers.inputs()[3] = null;
                    case 5 -> buffers.inputs()[3] = Arrays.copyOf(buffers.inputs()[3], 8);
                    case 6 -> buffers.table()[buffers.coefficients()[0][0] & 255] = new byte[8];
                    default -> throw new AssertionError();
                }
                compare(original, generated, left, right, 4, 4, 3, 4096);
                assertSame(plan, cache(after).get(null));
            }
            for (int[] bounds : new int[][]{{4, 0, 3, 4096}, {0, 4, 3, 4096}, {4, 4, -1, 4096},
                    {4, 4, Integer.MAX_VALUE, 1}, {4, 4, 3, Integer.MIN_VALUE}, {4, 4, 3, 5000}})
                compare(original, generated, Buffers.create(4, 4, 4110, 5), Buffers.create(4, 4, 4110, 5),
                        bounds[0], bounds[1], bounds[2], bounds[3]);
        }
    }

    @Test void parallelStableSourcesUseIndependentSnapshotsAndScratch() throws Exception {
        try (var before = compile(SOURCE, "parallel-before", 17); var after = compile(apply(17), "parallel-after", 17);
                var threads = Executors.newFixedThreadPool(4)) {
            var original = method(before); var generated = method(after); var barrier = new CyclicBarrier(4);
            var tasks = new ArrayList<java.util.concurrent.Callable<Void>>();
            for (int seed = 0; seed < 4; seed++) {
                int sourceSeed = seed;
                tasks.add(() -> {
                    var left = Buffers.create(5 + sourceSeed, 2 + sourceSeed % 3, 4620, sourceSeed);
                    var right = Buffers.create(5 + sourceSeed, 2 + sourceSeed % 3, 4620, sourceSeed);
                    barrier.await();
                    for (int call = 0; call < 12; call++) compare(original, generated, left, right,
                            right.outputs().length, right.inputs().length, 3, 4609);
                    return null;
                });
            }
            for (var future : threads.invokeAll(tasks)) future.get();
        }
    }

    @Test void selectionWithoutMemberInsertionKeepsPerCallPacking() throws Exception {
        var found = analyze(SOURCE, 17).evidence().stream().filter(e -> e.tableLoopInterchange() != null).findFirst().orElseThrow();
        var result = MathematicalAnalysis.analyze(JavaArrayStoreTest.parse(SOURCE), SOURCE, options(17), null, found.offset(), found.length());
        var document = new Document(SOURCE);
        var undo = result.newEdit().apply(document);
        assertFalse(document.get().contains("volatile"));
        assertTrue(document.get().contains("new int[n][256]"));
        assertTrue(analyze(document.get(), 17).replacements().isEmpty());
        undo.apply(document); assertEquals(SOURCE, document.get());
    }

    @Test void canonicalSourceAndCollidingMemberNamesRemainChecked() throws Exception {
        String source = JavaPackedTableOutputsTest.CANONICAL.replace("public class Sample {", """
                public class Sample {
                  private static int interchangeKernelPlan;
                  private static int interchangeKernelCache;
                """);
        String changed = apply(source, 17);
        assertTrue(changed.contains("class interchangeKernelPlan2"));
        assertTrue(changed.contains("interchangeKernelPlan2 interchangeKernelCache2"));
        try (var before = compile(source, "collision-before", 17); var after = compile(changed, "collision-after", 17)) {
            compare(method(before), method(after), Buffers.create(3, 4, 4110, 7), Buffers.create(3, 4, 4110, 7), 4, 3, 3, 4097);
            assertNotNull(cache(after).get(null));
        }
    }

    @Test void replayRejectsModifiedCacheContractsAndBindings() throws Exception {
        var receipt = analyze(SOURCE, 17).evidence().stream().filter(e -> e.tableLoopInterchange() != null).findFirst().orElseThrow();
        String generated = apply(17);
        for (var change : List.of(List.of("private static volatile", "private static"),
                List.of("private static final class", "private static class"),
                List.of("private final int[][]", "private int[][]"), List.of("== matrixRows[", "!= matrixRows["),
                List.of("cachedPlan.rows[cacheR][cacheV] == table[cacheR][cacheV]", "true"),
                List.of("interchangeKernelCache = cachedPlan;", "interchangeKernelCache = null;"),
                List.of("8 * packO", "7 * packO"))) {
            String changed = generated.replace(change.getFirst(), change.getLast());
            assertNotEquals(generated, changed, change.toString());
            assertThrows(IllegalArgumentException.class, () -> JavaTableLoopInterchange.replay(JavaArrayStoreTest.parse(SOURCE),
                    JavaArrayStoreTest.parse(changed), receipt.tableLoopInterchange(), receipt.offset(), receipt.replacement().length(),
                    new JavaValueSourceSummary.Work(options(17).workBudget(), options(17), () -> false)), change.toString());
        }
        String differentBinding = generated.replace("cachedPlan = interchangeKernelCache;", "cachedPlan = alternateCache;")
                .replace("private static volatile interchangeKernelPlan interchangeKernelCache;",
                        "private static volatile interchangeKernelPlan interchangeKernelCache;\nprivate static volatile interchangeKernelPlan alternateCache;");
        assertThrows(IllegalArgumentException.class, () -> JavaTableLoopInterchange.replay(JavaArrayStoreTest.parse(SOURCE),
                JavaArrayStoreTest.parse(differentBinding), receipt.tableLoopInterchange(), receipt.offset(), receipt.replacement().length(),
                new JavaValueSourceSummary.Work(options(17).workBudget(), options(17), () -> false)));
    }

    private URLClassLoader compile(String source, String folder, int target) throws Exception {
        Path directory = Files.createDirectories(temporary.resolve(folder)); Path file = directory.resolve("Sample.java");
        Files.writeString(file, source, StandardCharsets.UTF_8);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "--release", Integer.toString(target), "-Xlint:all,-options", "-Werror", "-d", directory.toString(), file.toString()));
        return new URLClassLoader(new URL[]{directory.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
    private static Method method(ClassLoader loader) throws ReflectiveOperationException {
        return loader.loadClass("Sample").getMethod("apply", byte[][].class, byte[][].class, byte[][].class, byte[][].class,
                int.class, int.class, int.class, int.class);
    }
    private static Field cache(ClassLoader loader) throws ReflectiveOperationException {
        var fields = Arrays.stream(loader.loadClass("Sample").getDeclaredFields()).filter(f -> Modifier.isVolatile(f.getModifiers())).toList();
        assertEquals(1, fields.size()); fields.getFirst().setAccessible(true); return fields.getFirst();
    }
    private record Buffers(byte[][] table, byte[][] coefficients, byte[][] inputs, byte[][] outputs) {
        static Buffers create(int inputs, int outputs, int length, int seed) {
            var value = new Buffers(new byte[257][260], new byte[outputs][inputs], new byte[inputs][length], new byte[outputs][length]);
            var random = new Random(seed);
            for (byte[][] matrix : new byte[][][]{value.table(), value.coefficients(), value.inputs(), value.outputs()})
                for (byte[] row : matrix) random.nextBytes(row);
            return value;
        }
    }
    private static void assertNoCallerArrays(Object plan, Buffers source) throws IllegalAccessException {
        var callers = new IdentityHashMap<Object, Boolean>();
        for (byte[][] matrix : new byte[][][]{source.table(), source.coefficients(), source.inputs(), source.outputs()}) {
            callers.put(matrix, true); for (byte[] row : matrix) callers.put(row, true);
        }
        // Coverage agents add synthetic bookkeeping fields to Java 8 classes.
        var fields = Arrays.stream(plan.getClass().getDeclaredFields()).filter(field -> !field.isSynthetic()).toList();
        assertEquals(Map.of("inputCount", int.class, "outputCount", int.class,
                "coefficients", byte[][].class, "rows", byte[][].class, "packed", int[][].class),
                fields.stream().collect(Collectors.toMap(Field::getName, Field::getType)));
        for (Field field : fields) {
            assertFalse(Modifier.isStatic(field.getModifiers()), field::toString);
            assertTrue(Modifier.isFinal(field.getModifiers()), field::toString); field.setAccessible(true); Object value = field.get(plan);
            assertFalse(callers.containsKey(value));
            if (value instanceof Object[] array) for (Object row : array) assertFalse(callers.containsKey(row));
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
        assertTrue(Arrays.deepEquals(left.table(), right.table()), "arbitrary nonlinear tables and aliases");
    }
}
