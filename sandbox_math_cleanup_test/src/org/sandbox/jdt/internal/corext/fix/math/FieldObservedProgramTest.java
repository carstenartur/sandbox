/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigInteger;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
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

    private static final String BRANCH_FLAG = "boolean flag = !a.testBit(0);";
    private static final Object[] PREFIX_VECTOR = {1, BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE};

    @Test void producerFrameMaySelectTheObservedBranch() throws Exception {
        String source = SOURCE.replace(BRANCH_FLAG, "boolean flag = new Throwable().getStackTrace()[0].getMethodName().length() == 7;");
        assertSameCallerBehavior(source, PREFIX_VECTOR);
    }

    @Test void transitiveHelperMayInspectTheProducerFrame() throws Exception {
        String source = SOURCE.replace("static boolean deliver", """
                static boolean select() { return caller(); }
                static boolean caller() { return new Throwable().getStackTrace()[2].getMethodName().length() == 7; }
                static boolean deliver""").replace(BRANCH_FLAG, "boolean flag = select();");
        assertSameCallerBehavior(source, PREFIX_VECTOR);
    }

    @Test void producerAndItsOriginalCallersShareLocalTypeIdentity() throws Exception {
        String source = SOURCE.replace("static boolean deliver", "static Class<?> witness; static boolean deliver")
                .replace(BRANCH_FLAG, """
                        enum Marker { VALUE }
                        if (witness == null) witness = Marker.class;
                        boolean flag = witness == Marker.class;""")
                .replace("Word input = new Word(seed, seed);", "deliver(a, b, g, new Word[1]); Word input = new Word(seed, seed);");
        assertSameCallerBehavior(source, PREFIX_VECTOR);
    }

    @Test void relocatingAPotentiallyNullLocalPreservesItsHelpfulNpeMessage() throws Exception {
        String source = SOURCE.replace("static boolean deliver", """
                static BigInteger trial(BigInteger a) { return a.signum() == 0 ? null : a; }
                static boolean deliver""").replace(BRANCH_FLAG, "BigInteger trial = trial(a); boolean flag = !trial.testBit(0);");
        assertSameCallerBehavior(source, PREFIX_VECTOR);
    }

    private static final String ARGUMENT_SUBTYPE = """
            final class Argument extends java.math.BigInteger {
                private static final long serialVersionUID = 1L;
                Argument(java.math.BigInteger value) { super(value.toByteArray()); }
                @Override public boolean testBit(int bit) {
                    return new Throwable().getStackTrace()[1].getMethodName().length() != 7;
                }
            }
            """;

    @Test void aVirtualBigIntegerCallCanObserveItsActualCallingFrame() throws Exception {
        String source = SOURCE.replace("Word input = new Word(seed, seed);", "a = new Argument(a); Word input = new Word(seed, seed);")
                + ARGUMENT_SUBTYPE;
        assertSameCallerBehavior(source, PREFIX_VECTOR);
    }

    @Test void anEarlierArgumentCannotReplaceAnAlreadyCheckedBigInteger() throws Exception {
        String source = SOURCE.replace("static boolean deliver(BigInteger a", """
                static BigInteger substitute(BigInteger a) { return new Argument(a); }
                static boolean deliver(boolean present, BigInteger a""")
                .replace(BRANCH_FLAG, "boolean flag = a.testBit(0); if (present) { flag = !a.testBit(0); }")
                .replace("Word input = new Word(seed, seed);", "BigInteger argument = a; Word input = new Word(seed, seed);")
                .replace("deliver(a, b, g, buffer);", "deliver((argument = substitute(argument)).signum() == 0, argument, b, g, buffer);")
                + ARGUMENT_SUBTYPE;
        assertSameCallerBehavior(source, PREFIX_VECTOR);
    }

    @Test void anEarlyProductCallCanTriggerCallerSensitiveModulusInitialization() throws Exception {
        String source = SOURCE.replace("BigInteger field = Q;", "BigInteger field = Modulus.Q;")
                .replace("static boolean deliver(BigInteger a", "static boolean deliver(Word input, BigInteger a")
                .replace(BRANCH_FLAG, "Word x = input.pre(input); " + BRANCH_FLAG + " if (flag) { x = x.pre(x); }")
                .replace("deliver(a, b, g, buffer);", "deliver(input.times(input), a, b, g, buffer);")
                .replace("int raw() {", "Word pre(Word b) { return new Word(data[0] + b.data[0] + Modulus.STAMP, data[1]); } int raw() {")
                .replace("return observed.raw();", "return observed.raw() + Modulus.STAMP;")
                + """
                final class Modulus {
                    static final int STAMP = stamp();
                    static final BigInteger Q = BigInteger.valueOf(19);
                    private static int stamp() {
                        for (StackTraceElement frame : new Throwable().getStackTrace())
                            if (frame.getMethodName().equals("deliver")) return 3;
                        return 8;
                    }
                }
                """;
        assertSameCallerBehavior(source, PREFIX_VECTOR);
    }

    @Test void changingGuardOutcomesMustPreserveTheIdentityOfAnArgumentDeclarationSite() throws Exception {
        String source = SOURCE.replace("static boolean deliver(BigInteger a", """
                static Class<?> markerType;
                static int changes;
                static boolean remember(Object marker) {
                    if (markerType == null) markerType = marker.getClass();
                    if (markerType != marker.getClass()) changes++;
                    return true;
                }
                static boolean deliver(boolean present, BigInteger a""")
                .replace(BRANCH_FLAG, "boolean flag = present; if (present) { flag = !a.testBit(0); }")
                .replace("Word input = new Word(seed, seed);", """
                        BigInteger argument = seed == 3 ? new Argument(a) : a;
                        Word input = new Word(seed, seed);""")
                .replace("deliver(a, b, g, buffer);", "deliver(remember(new Object() { /* marker */ }), argument, b, g, buffer);")
                .replace("return observed.raw();", "return observed.raw() + changes;")
                + """
                final class Argument extends java.math.BigInteger {
                    private static final long serialVersionUID = 1L;
                    Argument(java.math.BigInteger value) { super(value.toByteArray()); }
                }
                """;
        assertSameCallerBehavior(source, PREFIX_VECTOR, new Object[]{3, BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE});
    }

    private void assertSameCallerBehavior(String source, Object[]... calls) throws Exception {
        var result = analyze(source);
        var document = new Document(source);
        if (result.changed()) result.newEdit().apply(document);
        try (var before = compile(source); var after = compile(document.get())) {
            var original = entry(before);
            var applied = entry(after);
            for (var arguments : calls) assertEquals(run(original, arguments), run(applied, arguments));
        }
    }

    private static java.lang.reflect.Method entry(ClassLoader loader) throws ReflectiveOperationException {
        var method = loader.loadClass("Ocean").getDeclaredMethod("run", int.class, BigInteger.class, BigInteger.class, BigInteger.class);
        method.setAccessible(true);
        return method;
    }

    private static Object run(java.lang.reflect.Method method, Object[] args) throws Exception {
        try { return method.invoke(null, args); }
        catch (java.lang.reflect.InvocationTargetException failure) {
            return failure.getCause().getClass().getName() + "/" + failure.getCause().getMessage();
        }
    }

    private URLClassLoader compile(String source) throws Exception {
        Path dir = Files.createTempDirectory(temporary,"classes");
        Path java = Files.writeString(dir.resolve("Ocean.java"), source, StandardCharsets.UTF_8);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "17", "-proc:none",
                "-Xlint:all", "-Werror", "-d", dir.toString(), java.toString()));
        return new URLClassLoader(new URL[]{dir.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
}
