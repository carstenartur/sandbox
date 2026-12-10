/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import de.regelsuche.sdk.optimization.OptimizationBudget;

class JavaScratchWorkspaceTest {
    private static final String UNIT = "example/Multiplier.java";
    private static final OptimizationBudget BUDGET = new OptimizationBudget(200_000, 20_000, 32, 10_000);
    private static final String SOURCE = """
        package example;
        public final class Multiplier {
            public static long run(int n, long value) {
                long[] output = new long[1];
                recurse(n, value, output);
                return output[0];
            }
            private static void recurse(int n, long value, long[] output) {
                if (n < 2) { leaf(value, output); return; }
                recurse(n >>> 1, value, output);
                recurse(n - (n >>> 1), value + 1, output);
            }
            private static void leaf(long value, long[] output) {
                long[] table = new long[4];
                kernel(table, value, output);
                kernel(table, value + 3, output);
            }
            private static void kernel(long[] table, long value, long[] output) {
                table[1] = value;
                for (int i = 2; i < 4; i += 2) {
                    table[i] = table[i >>> 1] << 1;
                    table[i + 1] = table[i] ^ value;
                }
                output[0] ^= table[(int)value & 3];
                output[0] ^= table[((int)value >>> 2) & 3];
            }
        }
        """;
    @TempDir Path temporary;

    @Test void discoversCompilesAppliesAndUndoesRenamedRecursiveSources() throws Exception {
        for (String source : List.of(SOURCE, SOURCE.replace("Multiplier", "Renamed").replace("recurse", "descend")
                .replace("leaf", "bottom").replace("kernel", "calculate").replace("table", "buffer"))) {
            String unit = source.contains("class Renamed") ? "example/Renamed.java" : UNIT;
            var original = Map.of(unit, source);
            var candidate = analyze(original, unit).candidate().orElseThrow();
            assertEquals(List.of(), candidate.initialization().plan().resetCells());
            var plan = candidate.verify(original, unit, List.of(), 8, null);
            var changed = plan.apply(original);
            assertEquals(original, plan.undo(changed));
            assertEquals(run(original, unit), run(changed, unit));
            assertFalse(analyze(changed, unit).candidate().isPresent());
            assertThrows(IllegalArgumentException.class, () -> plan.apply(Map.of(unit, source + "\n")));
            assertEquals(1, count(changed.get(unit), "new long[4]"));
        }
    }

    @Test void rejectsEscapeStaleReadsAliasingOverlappingBorrowersAndUnknownInitialization() {
        for (String mutation : List.of(
                SOURCE.replace("table[1] = value;", "table[1] ^= value;"),
                SOURCE.replace("table[1] = value;", "if (value != 0) table[1] = value;"),
                SOURCE.replace("table[1] = value;", "long old = table[1]; table[1] = value + old;"),
                SOURCE.replace("table[1] = value;", "if (table == output) throw new IllegalStateException(); table[1] = value;"),
                SOURCE.replace("public final class Multiplier {", "public final class Multiplier { static long[] escaped;")
                    .replace("table[1] = value;", "escaped = table; table[1] = value;"),
                SOURCE.replace("kernel(table, value, output);", "kernel(table, value, table);"),
                SOURCE.replace("kernel(table, value, output);", "recurse(1, value, output); kernel(table, value, output);"),
                SOURCE.replace("kernel(table, value, output);", "new Thread(() -> kernel(table, value, output)).start();"),
                SOURCE.replace("recurse(n - (n >>> 1), value + 1, output);", ""),
                SOURCE.replace("i < 4", "i < (value & 3)"))) {
            assertFalse(analyze(Map.of(UNIT, mutation), UNIT).candidate().isPresent(), mutation);
        }
    }

    @Test void doesNotInferAnUnknownLoopIndexFromItsEntryValue() {
        String changed = SOURCE.replace("table[1] = value;", "table[1] = value;")
            .replace("output[0] ^= table[(int)value & 3];", "int j = 0; while (++j < 4) output[0] ^= table[j];");
        assertFalse(analyze(Map.of(UNIT, changed), UNIT).candidate().isPresent());
    }

    @Test void changedLoopBoundCannotCertifyInitializationOfSkippedCells() throws Exception {
        String source = countedKernel().replace("// CONTROL_UPDATE", "if ((value & 1) != 0) limit = 1;");
        var original = Map.of(UNIT, source);
        var result = analyze(original, UNIT);
        String diagnostic = result.reason();
        if (result.candidate().isPresent()) {
            var candidate = result.candidate().orElseThrow();
            var changed = candidate.verify(original, UNIT, List.of(), 8, null).apply(original);
            var fresh = run(original, UNIT); var shared = run(changed, UNIT);
            assertNotEquals(fresh, shared, "The admitted stale-cell example must change the actual Java result");
            int mismatch = 0;
            while (fresh.get(mismatch).equals(shared.get(mismatch))) mismatch++;
            diagnostic = "Mutable loop bound admitted stale cells: fresh=" + fresh.get(mismatch)
                + ", shared=" + shared.get(mismatch);
        }
        assertTrue(result.candidate().isEmpty(), diagnostic);
    }

    @Test void countedLoopControlsUseStableBindingsAcrossEveryWriteForm() throws Exception {
        String counted = countedKernel();
        String distinctField = counted.replace("public final class Multiplier {",
                "public final class Multiplier { static int limit;")
            .replace("// CONTROL_UPDATE", "Multiplier.limit = 1;");
        for (String valid : List.of(counted, distinctField)) {
            var original = Map.of(UNIT, valid);
            var candidate = analyze(original, UNIT).candidate().orElseThrow();
            var changed = candidate.verify(original, UNIT, List.of(), 8, null).apply(original);
            assertEquals(run(original, UNIT), run(changed, UNIT));
        }
        for (String update : List.of("limit = 1;", "limit -= 3;", "--limit;", "limit--;",
                "(limit) = 1;", "(limit) -= 3;", "--(limit);", "(limit)--;",
                "stride = 4;", "stride += 3;", "++stride;", "stride++;",
                "(stride) = 4;", "(stride) += 3;", "++(stride);", "(stride)++;",
                "i = 3;", "i += 3;", "++i;", "i++;",
                "(i) = 3;", "(i) += 3;", "++(i);", "(i)++;")) {
            String changed = counted.replace("// CONTROL_UPDATE", "if ((value & 1) != 0) { " + update + " }");
            assertTrue(analyze(Map.of(UNIT, changed), UNIT).candidate().isEmpty(), update);
        }
    }

    private static String countedKernel() {
        return SOURCE.replace("table[1] = value;", "int limit = 4; int stride = 1;")
            .replace("for (int i = 2; i < 4; i += 2)", "for (int i = 0; i < limit; i += stride)")
            .replace("table[i] = table[i >>> 1] << 1;", "table[i] = value;")
            .replace("table[i + 1] = table[i] ^ value;", "// CONTROL_UPDATE")
            .replace("output[0] ^= table[(int)value & 3];", "output[0] += table[3];")
            .replace("output[0] ^= table[((int)value >>> 2) & 3];", "");
    }

    @Test void parenthesizedLocalIndexWritesInvalidateRecoveredValues() throws Exception {
        String prefix = SOURCE.substring(0, SOURCE.indexOf("private static void kernel"));
        String kernel = """
            private static void kernel(long[] table, long value, long[] output) {
                int cell = 1;
                // INDEX_UPDATE
                table[cell] = value;
                output[0] += table[1];
            }
        }
        """;
        for (String update : List.of("(cell) = (int)value & 3;", "(cell) += (int)value & 1;",
                "++(cell);", "(cell)++;", "--(cell);", "(cell)--;")) {
            String source = prefix + kernel.replace("// INDEX_UPDATE", update);
            var original = Map.of(UNIT, source);
            var result = analyze(original, UNIT);
            String diagnostic = update;
            if (update.equals("(cell) = (int)value & 3;") && result.candidate().isPresent()) {
                var changed = result.candidate().orElseThrow().verify(original, UNIT, List.of(), 8, null).apply(original);
                var fresh = run(original, UNIT); var shared = run(changed, UNIT);
                assertNotEquals(fresh, shared, "The stale local-index proof must change the actual Java result");
                int mismatch = 0;
                while (fresh.get(mismatch).equals(shared.get(mismatch))) mismatch++;
                diagnostic = "Stale local index admitted: fresh=" + fresh.get(mismatch) + ", shared=" + shared.get(mismatch);
            }
            assertTrue(result.candidate().isEmpty(), diagnostic);
        }
    }

    @Test void parenthesizedScratchWritesAreNotReadOnlyAccesses() throws Exception {
        String overwrite = SOURCE.replace("table[1] = value;", "((table[1])) = value;");
        var originalOverwrite = Map.of(UNIT, overwrite);
        var accepted = analyze(originalOverwrite, UNIT).candidate().orElseThrow();
        var copied = accepted.verify(originalOverwrite, UNIT, List.of(), 8, null).apply(originalOverwrite);
        assertEquals(run(originalOverwrite, UNIT), run(copied, UNIT));
        for (String update : List.of("(table[1]) ^= value;", "++(table[1]);", "(table[1])++;",
                "--(table[1]);", "(table[1])--;", "if (value != 0) (table[1]) = value;")) {
            String source = SOURCE.replace("table[1] = value;", update);
            var original = Map.of(UNIT, source);
            var result = analyze(original, UNIT);
            String diagnostic = update;
            if (update.equals("(table[1]) ^= value;") && result.candidate().isPresent()) {
                var changed = result.candidate().orElseThrow().verify(original, UNIT, List.of(), 8, null).apply(original);
                var fresh = run(original, UNIT); var shared = run(changed, UNIT);
                assertNotEquals(fresh, shared, "An unrecorded scratch write must change the actual Java result");
                int mismatch = 0;
                while (fresh.get(mismatch).equals(shared.get(mismatch))) mismatch++;
                diagnostic = "Scratch write modeled as read: fresh=" + fresh.get(mismatch) + ", shared=" + shared.get(mismatch);
            }
            assertTrue(result.candidate().isEmpty(), diagnostic);
        }
    }

    @Test void repeatedLocalDeclarationsDiscardUnknownInitializerValues() throws Exception {
        String source = SOURCE.substring(0, SOURCE.indexOf("private static void kernel")) + """
            private static void kernel(long[] table, long value, long[] output) {
                output[0] += table[2];
                int next = 1;
                for (int i = 0; i < 2; i++) {
                    int index = next;
                    next += 1;
                    table[index] = value;
                }
            }
        }
        """;
        var stable = Map.of(UNIT, source.replace("next += 1;", ""));
        var stableCandidate = analyze(stable, UNIT).candidate().orElseThrow();
        var copied = stableCandidate.verify(stable, UNIT, List.of(), 8, null).apply(stable);
        assertEquals(run(stable, UNIT), run(copied, UNIT));

        var original = Map.of(UNIT, source);
        var result = analyze(original, UNIT);
        String diagnostic = result.reason();
        if (result.candidate().isPresent()) {
            var changed = result.candidate().orElseThrow().verify(original, UNIT, List.of(), 8, null).apply(original);
            var fresh = run(original, UNIT); var shared = run(changed, UNIT);
            assertNotEquals(fresh, shared, "A declaration reusing its previous value must change the actual Java result");
            int mismatch = 0;
            while (fresh.get(mismatch).equals(shared.get(mismatch))) mismatch++;
            diagnostic = "Stale declaration value admitted: fresh=" + fresh.get(mismatch) + ", shared=" + shared.get(mismatch);
        }
        assertTrue(result.candidate().isEmpty(), diagnostic);
    }

    @Test void boundsWorkAndKeepsCancellationWithoutCandidate() {
        var exhausted = JavaScratchWorkspace.analyze(Map.of(UNIT, SOURCE), UNIT, List.of(), 8,
            new OptimizationBudget(1, 2000, 32, 1000), null);
        assertEquals("WORK_LIMIT", exhausted.reason());
        var monitor = new org.eclipse.core.runtime.NullProgressMonitor();
        monitor.setCanceled(true);
        assertThrows(org.eclipse.core.runtime.OperationCanceledException.class,
            () -> JavaScratchWorkspace.analyze(Map.of(UNIT, SOURCE), UNIT, List.of(), 8, BUDGET, monitor));
    }

    @Test void selectedSourceIsRequiredAndStructuralReplaySharesTheRemainingWork() {
        assertEquals("SCRATCH_UNIT_NOT_FOUND", analyze(Map.of(UNIT, SOURCE), "example/Missing.java").reason());
        var original = Map.of(UNIT, SOURCE);
        var complete = analyze(original, UNIT);
        var limited = JavaScratchWorkspace.analyze(original, UNIT, List.of(), 8,
            new OptimizationBudget(complete.work() + 10, 20_000, 32, 10_000), null).candidate().orElseThrow();
        var exhausted = assertThrows(de.regelsuche.math.algorithms.certificates.CertificateWork.Stop.class,
            () -> limited.verify(original, UNIT, List.of(), 8, null));
        assertEquals("WORK_LIMIT", exhausted.getMessage());
    }

    @Test void secondIndependentWorkspaceRemainsDiscoverableAtItsCursor() throws Exception {
        String methods = SOURCE.substring(SOURCE.indexOf("public static long run"), SOURCE.lastIndexOf('}'));
        String later = methods.replace("run", "runLater").replace("recurse", "walkLater").replace("leaf", "bottomLater")
            .replace("kernel", "kernelLater").replace("value + 1", "value + 7");
        String source = SOURCE.substring(0, SOURCE.lastIndexOf('}')) + later + "}\n";
        var sources = Map.of(UNIT, source); int selected = source.lastIndexOf("long[] table =");
        var complete = JavaScratchWorkspace.analyze(sources, UNIT, List.of(), 8, selected, 0, BUDGET, null);
        var candidate = complete.candidate().orElseThrow(() -> new AssertionError(complete.reason()));
        assertTrue(candidate.selected(selected, 0)); assertFalse(candidate.selected(source.indexOf("long[] table ="), 0));
        assertTrue(candidate.replacement().contains(methods), "The earlier independent family remains byte-exact");
        var plan = candidate.verify(sources, UNIT, List.of(), 8, null); var changed = plan.apply(sources);
        assertEquals(sources, plan.undo(changed));
        assertEquals(run(sources, UNIT, "runLater"), run(changed, UNIT, "runLater"));
        assertEquals(run(sources, UNIT), run(changed, UNIT));
        assertTrue(analyze(sources, UNIT).candidate().orElseThrow().selected(source.indexOf("long[] table ="), 0));
        assertTrue(JavaScratchWorkspace.analyze(sources, UNIT, List.of(), 8, 0, source.length(), BUDGET, null)
            .candidate().orElseThrow().selected(source.indexOf("long[] table ="), 0));
        assertTrue(JavaScratchWorkspace.analyze(sources, UNIT, List.of(), 8, 0, 0, BUDGET, null).candidate().isEmpty());
        var insufficient = JavaScratchWorkspace.analyze(sources, UNIT, List.of(), 8, selected, 0,
            new OptimizationBudget(complete.work() - 1, 20_000, 32, 10_000), null);
        assertTrue(insufficient.candidate().isEmpty()); assertEquals("WORK_LIMIT", insufficient.reason());
        assertThrows(IllegalArgumentException.class, () -> JavaScratchWorkspace.analyze(sources, UNIT, List.of(), 8, -1, 1, BUDGET, null));
    }

    private static JavaScratchWorkspace.Analysis analyze(Map<String, String> sources, String unit) {
        return JavaScratchWorkspace.analyze(sources, unit, List.of(), 8, BUDGET, null);
    }

    private List<Long> run(Map<String, String> sources, String unit) throws Exception {
        return run(sources, unit, "run");
    }
    private List<Long> run(Map<String, String> sources, String unit, String entryMethod) throws Exception {
        Path root = Files.createTempDirectory(temporary, "compiled-");
        var arguments = new ArrayList<>(List.of("--release", "8", "-Xlint:all,-options", "-Werror", "-d", root.toString()));
        for (var entry : sources.entrySet()) {
            Path file = root.resolve(entry.getKey());
            Files.createDirectories(java.util.Objects.requireNonNull(file.getParent())); Files.writeString(file, entry.getValue());
            arguments.add(file.toString());
        }
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(String[]::new)));
        try (var loader = new URLClassLoader(new java.net.URL[] { root.toUri().toURL() }, ClassLoader.getPlatformClassLoader())) {
            var method = loader.loadClass(unit.replace('/', '.').replace(".java", "")).getMethod(entryMethod, int.class, long.class);
            var values = new ArrayList<Long>();
            for (int n : new int[] {0, 1, 2, 3, 11, 12, 31, 128})
                for (long value : new long[] {0, 1, 2, 17, -1, Long.MIN_VALUE, Long.MAX_VALUE})
                    values.add((Long) method.invoke(null, n, value));
            return values;
        }
    }

    private static int count(String source, String value) {
        return (source.length() - source.replace(value, "").length()) / value.length();
    }
}
