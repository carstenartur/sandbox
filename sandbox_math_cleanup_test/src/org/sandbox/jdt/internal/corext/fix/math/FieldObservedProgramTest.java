/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigInteger;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.tools.ToolProvider;
import org.eclipse.jface.text.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FieldObservedProgramTest {
    @TempDir Path temporary;
    static final String CALLER = """
        static boolean deliver(BigInteger a, BigInteger b, BigInteger g, Word[] buffer) {
            boolean flag = !a.testBit(0);
            buffer[0] = recover(a, b, g);
            return flag;
        }
        static int run(int seed, BigInteger a, BigInteger b, BigInteger g) {
            Word input = new Word(seed, seed);
            Word scale = input.times(input);
            Word[] buffer = new Word[1];
            boolean square = deliver(a, b, g, buffer);
            Word observed;
            if (square) {
                observed = buffer[0].times(scale);
            } else {
                observed = input.times(input).times(buffer[0]).times(scale);
            }
            if (input.parity() != observed.parity()) {
                observed = observed.flip();
            }
            return observed.raw();
        }
        """;
    static final String WORD = """
        final class Word {
            final int[] data;
            Word(int x, int y) { this.data = new int[]{x, y}; }
            Word times(Word b) { return new Word(data[0] * b.data[0] % 19, data[1] * b.data[0] % 19); }
            int parity() { return (data[0] == 0 ? data[1] : data[0]) & 1; }
            Word flip() { return new Word((19-data[0]) % 19, (19-data[1]) % 19); }
            int raw() { return 100 * data[0] + data[1]; }
        }
        """;
    static final String SOURCE = GuardedQuadraticRootSourceTest.ORIGINAL.replace("static long pack", CALLER + "static Word pack")
            .replace("static long recover", "static Word recover")
            .replace("left.longValueExact()*1000L + right.longValueExact()", "new Word(left.intValueExact(), right.intValueExact())") + WORD;

    static MathematicalAnalysis.Analysis analyze(String source) {
        return analyze(source, NormalizedScalarObservationTest.OPTIONS.workBudget(), source.indexOf("if (input.parity()"), 1);
    }

    private static MathematicalAnalysis.Analysis analyze(String source, long workBudget, int selection, int length) {
        var ast = NormalizedScalarObservationTest.parse(source);
        var values = new java.util.HashMap<>(NormalizedScalarObservationTest.OPTIONS.toMap());
        values.put(MathCleanUpOptions.ROOT_OBSERVER_GUARD,"true");
        values.put(MathCleanUpOptions.WORK_BUDGET, Long.toString(workBudget));
        return MathematicalAnalysis.analyze(ast, source, MathCleanUpOptions.parse(values,17), null, selection, length,
                new MathematicalAnalysis.SourceEnvironment("Ocean.java",java.util.List.of(),java.util.List.of(),java.util.List.of(),
                org.sandbox.jdt.math.tests.StrictCompilerOptions.allWarnings(17)));
    }

    @Test void wholeFileWithInsufficientWorkReportsTheBudgetAndEmitsNoEdit() {
        var result = analyze(SOURCE, 100, -1, 0);
        assertFalse(result.changed());
        assertTrue(result.evidence().isEmpty());
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.code().equals("BUDGET_EXCEEDED")
                && d.stage() == MathematicalAnalysis.Stage.BUDGET));
    }

    @Test void ordinaryRuntimeProfileKeepsTheExactProducer() {
        var result = NormalizedScalarObservationTest.analyze(SOURCE, SOURCE.indexOf("if (input.parity()"));
        assertTrue(result.evidence().stream().noneMatch(r -> r.fieldRoot() != null && r.fieldRoot().observer() != null));
        assertFalse(MathCleanUpOptions.defaults(17).rootObserverGuard());
    }

    @Test void receiversAreComparedInTheirEntireRepresentationOrTheExactSourceRuns() throws Exception {
        for (String original : new String[]{SOURCE,
                SOURCE.replace("return (data[0] == 0 ? data[1] : data[0]) & 1;", "return 0;"),
                SOURCE.replace("int parity() {", "int parity() { if (data[1] == 17) throw new IllegalStateException(\"value\");")}) {
            var result = analyze(original);
            var evidence = result.evidence().stream().filter(r -> r.fieldRoot() != null && r.fieldRoot().observer() != null).findFirst()
                    .orElseThrow(() -> new AssertionError(result.diagnostics().stream().filter(d -> d.code().contains("FIELD_OBSERVATION")).toList()));
            var document = new Document(original);
            var undo = result.newEdit().apply(document);
            String generated = document.get();
            assertFalse(evidence.fieldRoot().certificate().program().unequal().normalizeRealCharacter());
            undo.apply(document);
            assertEquals(original, document.get());
            try (var source = compile(original); var applied = compile(generated)) {
                var originalCall = source.loadClass("Ocean").getDeclaredMethod("run", int.class, BigInteger.class, BigInteger.class, BigInteger.class);
                var appliedCall = applied.loadClass("Ocean").getDeclaredMethod("run", int.class, BigInteger.class, BigInteger.class, BigInteger.class);
                originalCall.setAccessible(true); appliedCall.setAccessible(true);
                int vectors = 0;
                for (int a = 0; a < 19; a++) for (int b = 0; b < 19; b++) for (int g = 0; g < 19; g++) {
                    if ((g*g - a*a - b*b) % 19 != 0) continue;
                    for (int seed : new int[]{0,1,2,3,7}) {
                        Object[] args = {seed, BigInteger.valueOf(a), BigInteger.valueOf(b), BigInteger.valueOf(g)};
                        assertEquals(run(originalCall, args), run(appliedCall, args));
                        vectors++;
                    }
                }
                assertTrue(vectors > 1000);
            }
        }
    }

    @Test void aRawReadAnEscapingInputOrAnIdentityObservationPreventsTheSpecialization() {
        for (String variant : new String[]{
                SOURCE.replace("static boolean deliver", "static Word other; static boolean deliver")
                        .replace("Word observed;", "other = buffer[0]; Word observed;"),
                SOURCE.replace("static boolean deliver", "static Word other; static boolean deliver")
                        .replace("Word[] buffer = new Word[1];", "other = scale; Word[] buffer = new Word[1];"),
                SOURCE.replace("return observed.raw();", "return System.identityHashCode(observed);"),
                SOURCE.replace("if (input.parity() != observed.parity())", "if (observed.parity() != observed.parity())")}) {
            var result = analyze(variant);
            assertTrue(result.evidence().stream().noneMatch(r -> r.fieldRoot() != null && r.fieldRoot().observer() != null));
        }
    }

    private static Object run(java.lang.reflect.Method method, Object[] args) throws Exception {
        try { return method.invoke(null, args); }
        catch (java.lang.reflect.InvocationTargetException failure) {
            return failure.getCause().getClass().getName() + "/" + failure.getCause().getMessage();
        }
    }

    private URLClassLoader compile(String source) throws Exception {
        Path dir = Files.createTempDirectory(temporary,"classes");
        Path java = Files.writeString(dir.resolve("Ocean.java"), source);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "17", "-proc:none",
                "-Xlint:all", "-Werror", "-d", dir.toString(), java.toString()));
        return new URLClassLoader(new URL[]{dir.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
}
