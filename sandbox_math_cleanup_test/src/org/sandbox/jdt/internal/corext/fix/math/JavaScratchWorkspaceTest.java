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
