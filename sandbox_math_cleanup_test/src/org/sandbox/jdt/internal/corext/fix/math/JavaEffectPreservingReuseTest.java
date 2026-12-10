/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import de.regelsuche.sdk.optimization.OptimizationBudget;
import de.regelsuche.sdk.optimization.NumericKind;

class JavaEffectPreservingReuseTest {
    private static final String UNIT = "sample/CheckedBytes.java"; //$NON-NLS-1$
    private static final OptimizationBudget BUDGET = new OptimizationBudget(1_000_000, 20_000, 4, 20_000);
    private static final String SOURCE = """
        package sample;
        public final class CheckedBytes {
            public static int checks;
            public static int fail;
            private static void policy() {
                if (++checks == fail) throw new IllegalStateException("policy " + checks);
            }
            private static byte[] calculate(byte[] input, byte[] prefix) {
                byte[] result = new byte[8];
                policy();
                for (int i = 0; i < input.length; i++) {
                    result[i & 7] = (byte)(result[i & 7] * 31 + input[i] + prefix[0]);
                }
                return result;
            }
            public static int run(int seed) {
                checks = 0;
                byte[] input = new byte[32];
                for (int i = 0; i < input.length; i++) input[i] = (byte)(i ^ seed);
                byte[] first = calculate(input, new byte[]{3});
                int previous = first[0];
                byte[] second = calculate(input, new byte[]{3});
                first[0] = 99;
                return (second[0] << 16) ^ previous ^ checks;
            }
        }
        """;
    @TempDir Path temporary;

    @Test void preservesResultsEffectsThrowingPrefixesFreshnessAndUndo() throws Exception {
        var proposal = analyze(SOURCE).orElseThrow();
        assertEquals(1, proposal.proof().reusedComputations());
        var before = Map.of(UNIT, SOURCE);
        var after = proposal.sources().apply(before);
        assertEquals(before, proposal.sources().undo(after));
        assertThrows(IllegalArgumentException.class, () -> proposal.sources().apply(Map.of(UNIT, SOURCE + "\n"))); //$NON-NLS-1$
        try (var old = compile(SOURCE, "before"); var changed = compile(after.get(UNIT), "after")) { //$NON-NLS-1$ //$NON-NLS-2$
            var a = old.loadClass("sample.CheckedBytes"); var b = changed.loadClass("sample.CheckedBytes"); //$NON-NLS-1$ //$NON-NLS-2$
            for (int fail = 0; fail <= 3; fail++) for (int seed = -128; seed < 128; seed++) {
                a.getField("fail").setInt(null, fail); b.getField("fail").setInt(null, fail); //$NON-NLS-1$ //$NON-NLS-2$
                assertEquals(run(a, seed), run(b, seed));
                assertEquals(a.getField("checks").getInt(null), b.getField("checks").getInt(null)); //$NON-NLS-1$ //$NON-NLS-2$
            }
        }
    }

    @Test void namesAreNotEligibilityAndAlreadySpecializedCallsAreStable() {
        String renamed = SOURCE.replace("calculate", "mixer").replace("input", "payload") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                .replace("result", "output").replace("policy", "guard"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
        assertTrue(analyze(renamed).isPresent());
        var proposal = analyze(SOURCE).orElseThrow();
        assertTrue(analyze(proposal.sources().apply(Map.of(UNIT, SOURCE)).get(UNIT)).isEmpty());
    }

    @Test void rejectsChangesEscapesBorrowedArraysStateAndIdentityReads() {
        for (String invalid : List.of(
                SOURCE.replace("int previous = first[0];", "int previous = first[0]; input[0]++;"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("int previous = first[0];", "int previous = first[0]; first[0]++;"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("int previous = first[0];", "int previous = first[0]; (input[0])++;"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("int previous = first[0];", "int previous = first[0]; (first[0]) = 9;"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("byte[] first = calculate", "Runnable laterChange = () -> { input[0]++; }; byte[] first = calculate") //$NON-NLS-1$ //$NON-NLS-2$
                    .replace("int previous = first[0];", "int previous = first[0]; laterChange.run();"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("byte[] first = calculate", "Runnable laterChange = new Runnable() { public void run() { input[0]++; } }; byte[] first = calculate") //$NON-NLS-1$ //$NON-NLS-2$
                    .replace("int previous = first[0];", "int previous = first[0]; laterChange.run();"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("int previous = first[0];", "int previous = System.identityHashCode(first);"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("int previous = first[0];", "int previous = first[0]; saved = input;") //$NON-NLS-1$ //$NON-NLS-2$
                    .replace("public static int checks;", "public static int checks; public static byte[] saved;"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("+ prefix[0]", "+ prefix[0] + checks"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("+ prefix[0]", "+ prefix[0] + table[0]") //$NON-NLS-1$ //$NON-NLS-2$
                    .replace("public static int checks;", "public static int checks; static final byte[] table = {1};"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("+ prefix[0]", "+ prefix[0] + opaque()") //$NON-NLS-1$ //$NON-NLS-2$
                    .replace("public static int checks;", "public static int checks; private static int opaque() { return 7; }"), //$NON-NLS-1$ //$NON-NLS-2$
                SOURCE.replace("byte[] first = calculate", "byte[] alias = input; byte[] first = calculate"))) { //$NON-NLS-1$ //$NON-NLS-2$
            assertTrue(analyze(invalid).isEmpty(), invalid);
        }
    }

    @Test void cancellationAndSourceSizeBoundDoNotProduceProposal() {
        var monitor = new org.eclipse.core.runtime.NullProgressMonitor(); monitor.setCanceled(true);
        assertThrows(IllegalArgumentException.class, () -> JavaEffectPreservingReuse.analyze(Map.of(UNIT, SOURCE),
                UNIT, List.of(), 17, BUDGET, monitor));
        assertThrows(IllegalArgumentException.class, () -> JavaEffectPreservingReuse.analyze(Map.of(UNIT, SOURCE),
                UNIT, List.of(), 17, new OptimizationBudget(10, 20, 2, 1_000), null));
    }

    @Test void selectionAndNativeInspectionContinueTheOriginalWorkAccount() {
        var proposal = analyze(SOURCE).orElseThrow();
        assertTrue(proposal.selected(SOURCE.indexOf("byte[] second"), 0)); //$NON-NLS-1$
        assertTrue(proposal.selected(SOURCE.indexOf("byte[] calculate"), 10)); //$NON-NLS-1$
        assertFalse(proposal.selected(SOURCE.indexOf("void policy"), 1)); //$NON-NLS-1$
        assertFalse(proposal.selected(-1, 0)); assertFalse(proposal.selected(0, -1));
        assertFalse(proposal.selected(Integer.MAX_VALUE, Integer.MAX_VALUE));
        proposal.inspectionWork(1);
        assertThrows(IllegalArgumentException.class, () -> proposal.inspectionWork(-1));
        assertThrows(IllegalArgumentException.class, () -> proposal.inspectionWork(BUDGET.maximumWork()));
        var monitor = new org.eclipse.core.runtime.NullProgressMonitor();
        var cancelled = JavaEffectPreservingReuse.analyze(Map.of(UNIT, SOURCE), UNIT, List.of(), 17, BUDGET, monitor).orElseThrow();
        monitor.setCanceled(true);
        assertThrows(IllegalArgumentException.class, () -> cancelled.inspectionWork(0));
    }

    @Test void laterCallerOfTheSamePureHelperHasItsOwnSelectedProposal() throws Exception {
        String first = SOURCE.substring(SOURCE.indexOf("public static int run"), SOURCE.lastIndexOf('}'));
        String source = SOURCE.substring(0, SOURCE.lastIndexOf('}')) + first.replace("run(", "runLater(")
            .replace("new byte[32]", "new byte[17]") + "}\n";
        var sources = Map.of(UNIT, source); int offset = source.lastIndexOf("byte[] second");
        var selected = JavaEffectPreservingReuse.analyze(sources, UNIT, List.of(), 17, offset, 0, BUDGET, null).orElseThrow();
        assertTrue(selected.selected(offset, 0)); assertFalse(selected.selected(source.indexOf("byte[] second"), 0));
        var changed = selected.sources().apply(sources); assertTrue(changed.get(UNIT).contains(first));
        assertEquals(sources, selected.sources().undo(changed));
        assertTrue(analyze(source).orElseThrow().selected(source.indexOf("byte[] second"), 0));
        assertTrue(JavaEffectPreservingReuse.analyze(sources, UNIT, List.of(), 17, 0, source.length(), BUDGET, null)
            .orElseThrow().selected(source.indexOf("byte[] second"), 0));
        assertTrue(JavaEffectPreservingReuse.analyze(sources, UNIT, List.of(), 17, 0, 0, BUDGET, null).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> JavaEffectPreservingReuse.analyze(sources, UNIT, List.of(), 17, -1, 1, BUDGET, null));
        assertThrows(IllegalArgumentException.class, () -> selected.inspectionWork(BUDGET.maximumWork()));
        try (var before = compile(source, "before-selection"); var after = compile(changed.get(UNIT), "after-selection")) {
            var a = before.loadClass("sample.CheckedBytes"); var b = after.loadClass("sample.CheckedBytes");
            for (String method : List.of("run", "runLater")) for (int fail = 0; fail <= 3; fail++) for (int seed = -16; seed < 16; seed++) {
                a.getField("fail").setInt(null, fail); b.getField("fail").setInt(null, fail);
                assertEquals(run(a, seed, method), run(b, seed, method));
                assertEquals(a.getField("checks").getInt(null), b.getField("checks").getInt(null));
            }
        }
    }

    @Test void retainedNumericKindsIncludeDeclarationsAndPromotedComputations() {
        assertEquals(Set.of(NumericKind.BYTE, NumericKind.INT), analyze(SOURCE).orElseThrow().numericKinds());
        for (var kind : List.of(NumericKind.SHORT, NumericKind.CHAR, NumericKind.LONG, NumericKind.FLOAT, NumericKind.DOUBLE)) {
            String type = kind.name().toLowerCase(java.util.Locale.ROOT);
            String wider = SOURCE.replace("result[i & 7] =", type + " mixed = (" + type + ") input[i]; result[i & 7] =") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                    .replace("+ input[i] + prefix", "+ mixed + prefix"); //$NON-NLS-1$ //$NON-NLS-2$
            assertEquals(Set.of(NumericKind.BYTE, NumericKind.INT, kind), analyze(wider).orElseThrow().numericKinds());
        }
    }

    @Test void retainedChecksCannotDependOnTheChangedHelperFrame() {
        String frameSensitive = SOURCE.replace("if (++checks == fail)", //$NON-NLS-1$
                "if (Thread.currentThread().getStackTrace()[2].getMethodName().endsWith(\"Shared\"))"); //$NON-NLS-1$
        assertTrue(analyze(frameSensitive).isEmpty());
        String callback = SOURCE.replace("if (++checks == fail)", "callback.run(); if (++checks == fail)") //$NON-NLS-1$ //$NON-NLS-2$
                .replace("public static int checks;", "public static int checks; static Runnable callback;"); //$NON-NLS-1$ //$NON-NLS-2$
        assertTrue(analyze(callback).isEmpty());
        String indirect = SOURCE.replace("if (++checks == fail)", "if (inspect())") //$NON-NLS-1$ //$NON-NLS-2$
                .replace("private static void policy()", //$NON-NLS-1$
                    "private static boolean inspect() { return Thread.currentThread().getStackTrace().length > 0; } private static void policy()"); //$NON-NLS-1$
        assertTrue(analyze(indirect).isEmpty());
        String implicit = SOURCE.replace("public static int checks;", //$NON-NLS-1$
                "public static int checks; static Object observer = new Object() { public String toString() { return Thread.currentThread().getStackTrace()[2].getMethodName(); } };") //$NON-NLS-1$
                .replace("\"policy \" + checks", "\"policy \" + observer"); //$NON-NLS-1$ //$NON-NLS-2$
        assertTrue(analyze(implicit).isEmpty());
        String assertion = implicit.replace("if (++checks == fail) throw new IllegalStateException(\"policy \" + observer);", //$NON-NLS-1$
                "assert ++checks != fail : observer;"); //$NON-NLS-1$
        assertTrue(analyze(assertion).isEmpty());
    }

    private static java.util.Optional<JavaEffectPreservingReuse.Proposal> analyze(String source) {
        return JavaEffectPreservingReuse.analyze(Map.of(UNIT, source), UNIT, List.of(), 17, BUDGET, null);
    }
    private URLClassLoader compile(String source, String variant) throws Exception {
        Path root = Files.createDirectory(temporary.resolve(variant));
        Path java = root.resolve(UNIT); Files.createDirectories(Objects.requireNonNull(java.getParent())); Files.writeString(java, source);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "17", //$NON-NLS-1$ //$NON-NLS-2$
                "-Xlint:all", "-Werror", "-d", root.toString(), java.toString())); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        return new URLClassLoader(new java.net.URL[] { root.toUri().toURL() }, ClassLoader.getPlatformClassLoader());
    }
    private static Object run(Class<?> type, int seed) throws Exception {
        return run(type, seed, "run"); //$NON-NLS-1$
    }
    private static Object run(Class<?> type, int seed, String method) throws Exception {
        try { return type.getMethod(method, int.class).invoke(null, seed); }
        catch (java.lang.reflect.InvocationTargetException failure) {
            return failure.getCause().getClass().getName() + ":" + failure.getCause().getMessage(); //$NON-NLS-1$
        }
    }
}
