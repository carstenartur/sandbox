/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.math.tests;

import static org.junit.jupiter.api.Assertions.*;

import de.regelsuche.sdk.optimization.NumericKind;
import de.regelsuche.sdk.optimization.OptimizationGoal;
import de.regelsuche.sdk.optimization.SafetyProfile;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import javax.tools.ToolProvider;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jface.text.Document;
import org.eclipse.text.edits.TextEdit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sandbox.jdt.internal.corext.fix.math.MathCleanUpOptions;
import org.sandbox.jdt.internal.corext.fix.math.MathematicalAnalysis;

/** Real source contracts and separately compiled Java, without a library-specific selector. */
class JavaBarrettSourceRoundTripTest {
    @TempDir Path temporary;

    @Test void boundedHelpersEnterTheOrdinaryModularOptimizerAcrossRingsAndNames() throws Exception {
        int transformed = 0;
        for (BigInteger modulus : List.of(BigInteger.TWO, BigInteger.valueOf(8), BigInteger.valueOf(43),
                BigInteger.valueOf(57), BigInteger.ONE.shiftLeft(127).multiply(BigInteger.valueOf(3)).add(BigInteger.ONE))) {
            String source = factorySource(modulus);
            if (modulus.testBit(0)) source = source.replace("reduce", "remainderOf").replace("quotient", "upper")
                    .replace("residue", "lower").replace("MODULUS", "RING");
            var result = analyze(source, 2_000_000, true);
            if (result.changed()) transformed++;
            else assertTrue(result.diagnostics().stream().anyMatch(d -> d.code().equals("GUARD_COST_EXCEEDS_BENEFIT")
                    || d.message().equals("RECEIVER_GUARD_RUNTIME_COST_UNQUALIFIED")), result.diagnostics().toString());
            String generated = apply(source, result);
            assertTrue(result.evidence().stream().allMatch(region -> region.cost().estimatedRuntimeImprovement()));
            if (result.changed()) assertTrue(generated.contains("getClass()"), generated);
            assertFalse(generated.contains("de.regelsuche"));
            Method before = compile(source), after = compile(generated);
            for (int input = -100; input <= 100; input++) {
                BigInteger value = BigInteger.valueOf(input);
                BigInteger expected = value.mod(modulus).pow(7).mod(modulus);
                assertEquals(expected, before.invoke(null, (long) input));
                assertEquals(expected, after.invoke(null, (long) input));
            }
        }
        assertTrue(transformed > 0, "At least one complete source projection must pass ordinary search, cost and Java replay");
    }

    @Test void wrongKernelParametersBranchesAndEffectsRemainUnqualified() {
        String source = source(BigInteger.valueOf(43));
        for (String changed : List.of(source.replace("valueOf(95)", "valueOf(94)"),
                source.replace("shiftRight(12)", "shiftRight(11)"),
                source.replace(">= 0", "> 0"),
                source.replace("if (residue.compareTo(MODULUS) >= 0) residue = residue.subtract(MODULUS);\n", ""),
                source.replace("return residue;", "System.nanoTime(); return residue;"))) {
            var result = analyze(changed, 2_000_000, true);
            assertFalse(result.changed(), result.diagnostics().toString());
        }
    }

    @Test void unknownAndNegativeBoundsAndForeignClassInitializationAreNotAssumptions() {
        String source = source(BigInteger.valueOf(43));
        for (String changed : List.of(source.replace("reduce(bounded.multiply(bounded))", "reduce(input)"),
                source.replace("reduce(bounded.multiply(bounded))", "reduce(bounded.negate())"),
                source.replace("input.mod(MODULUS)", "input.mod(BigInteger.ZERO)"),
                source.replace("value.multiply(BigInteger.valueOf(95))", "value.multiply(Foreign.RECIPROCAL)")
                    + "\nclass Foreign { static final BigInteger RECIPROCAL = BigInteger.valueOf(95); static { System.nanoTime(); } }\n")) {
            var result = analyze(changed, 2_000_000, true);
            assertFalse(result.changed(), result.diagnostics().toString());
        }
    }

    @Test void explicitOptInWorkAndCancellationRemainRequired() {
        String source = source(BigInteger.valueOf(43));
        assertFalse(analyze(source, 2_000_000, false).changed());
        assertFalse(analyze(source, 1_000, true).changed());
        var monitor = new NullProgressMonitor(); monitor.setCanceled(true);
        var result = MathTestSupport.analyze(MathTestSupport.parse(source), source, options(2_000_000, true), monitor,
                source.indexOf("BigInteger bounded"), source.indexOf("private static BigInteger") - source.indexOf("BigInteger bounded"));
        assertFalse(result.changed());
    }

    @Test void aSingleProjectedSquareDoesNotPayForTheReceiverGuard() {
        String source = source(BigInteger.valueOf(43));
        int start = source.indexOf("BigInteger power2"), end = source.indexOf("return result.mod");
        source = source.substring(0, start) + "BigInteger result = reduce(bounded.multiply(bounded));\n"
                + source.substring(end);
        var result = analyze(source, 2_000_000, true);
        assertFalse(result.changed(), result.diagnostics().toString());
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.code().equals("GUARD_COST_EXCEEDS_BENEFIT")));
    }

    @Test void shorteningAChainMayNotRemoveItsEarlyNarrowReduction() {
        String source = source(BigInteger.valueOf(43));
        int start = source.indexOf("BigInteger power2"), end = source.indexOf("return result.mod");
        source = source.substring(0, start) + """
                BigInteger power2 = reduce(bounded.multiply(bounded));
                BigInteger power3 = reduce(power2.multiply(bounded));
                BigInteger power4 = reduce(power3.multiply(bounded));
                BigInteger power5 = reduce(power4.multiply(bounded));
                BigInteger power6 = reduce(power5.multiply(bounded));
                BigInteger result = reduce(power6.multiply(bounded));
                """ + source.substring(end);
        assertFalse(analyze(source, 2_000_000, true).changed());
    }

    @Test void unprovedReceiverCostsKeepNullAndVirtualCallsOnTheOriginalPath() throws Exception {
        String source = source(BigInteger.valueOf(43));
        var result = analyze(source, 2_000_000, true);
        assertFalse(result.changed(), result.diagnostics().toString());
        Method before = compile(source), after = compile(apply(source, result));
        Throwable original = assertThrows(InvocationTargetException.class, () -> before.invoke(null, new Object[]{null})).getCause();
        Throwable replacement = assertThrows(InvocationTargetException.class, () -> after.invoke(null, new Object[]{null})).getCause();
        assertEquals(original.getClass(), replacement.getClass());
        var first = new ObservedInteger(7); var second = new ObservedInteger(7);
        assertEquals(before.invoke(null, first), after.invoke(null, second));
        assertEquals(1, first.observations); assertEquals(first.observations, second.observations);
    }

    @Test void constantsReadOnlyByTheHelperKeepRecursiveInitializationOnTheOriginalPath() throws Exception {
        BigInteger modulus = BigInteger.ONE.shiftLeft(127).multiply(BigInteger.valueOf(3));
        String literal = "new BigInteger(\"" + modulus + "\")";
        String source = factorySource(modulus).replace("input.mod(MODULUS)", "input.mod(" + literal + ")")
                .replace("return result.mod(MODULUS);", "return result.mod(" + literal + ");")
                .replace("private static final BigInteger MODULUS", """
                        private static final boolean SAW_NULL = observeInitialization();
                        private static boolean observeInitialization() {
                            try { compute(1L); return false; }
                            catch (NullPointerException expected) { return true; }
                        }
                        public static boolean sawNull() { return SAW_NULL; }
                        private static final BigInteger MODULUS
                        """);
        var result = analyze(source, 2_000_000, true);
        assertTrue(result.changed(), result.diagnostics().toString());
        Method before = compile(source), after = compile(apply(source, result));
        assertEquals(before.invoke(null, 2L), after.invoke(null, 2L));
        assertEquals(true, before.getDeclaringClass().getMethod("sawNull").invoke(null));
        assertEquals(true, after.getDeclaringClass().getMethod("sawNull").invoke(null));
        String shadowed = source.replace("compute(long operand)", "compute(long operand, BigInteger MODULUS)")
                .replace("compute(1L)", "compute(1L, BigInteger.ONE)");
        assertFalse(analyze(shadowed, 2_000_000, true).changed());
    }

    private static String source(BigInteger modulus) {
        int shift = 2 * modulus.bitLength();
        BigInteger reciprocal = BigInteger.ONE.shiftLeft(shift).divide(modulus);
        return """
                import java.math.BigInteger;
                public class Calculation {
                    private static final BigInteger MODULUS = new BigInteger("${modulus}");
                    public static BigInteger compute(BigInteger input) {
                        BigInteger bounded = input.mod(MODULUS);
                        BigInteger power2 = reduce(bounded.multiply(bounded));
                        BigInteger power3 = reduce(power2.multiply(bounded));
                        BigInteger power4 = reduce(power3.multiply(bounded));
                        BigInteger power5 = reduce(power4.multiply(bounded));
                        BigInteger power6 = reduce(power5.multiply(bounded));
                        BigInteger result = reduce(power6.multiply(bounded));
                        return result.mod(MODULUS);
                    }
                    private static BigInteger reduce(BigInteger value) {
                        BigInteger quotient = value.multiply(${reciprocal}).shiftRight(${shift});
                        BigInteger residue = value.subtract(quotient.multiply(MODULUS));
                        if (residue.compareTo(MODULUS) >= 0) { residue = residue.subtract(MODULUS); }
                        if (residue.compareTo(MODULUS) >= 0) residue = residue.subtract(MODULUS);
                        return residue;
                    }
                }
                """.replace("${modulus}", modulus.toString())
                        .replace("${reciprocal}", reciprocal.bitLength() < 63 ? "BigInteger.valueOf(" + reciprocal + ")"
                                : "new BigInteger(\"" + reciprocal + "\")")
                        .replace("${shift}", Integer.toString(shift));
    }

    private static String factorySource(BigInteger modulus) {
        return source(modulus).replace("compute(BigInteger input) {",
                "compute(long operand) {\n        BigInteger input = BigInteger.valueOf(operand);");
    }

    private static MathCleanUpOptions options(long work, boolean optIn) {
        return new MathCleanUpOptions(true, Set.of(NumericKind.BIG_INTEGER), SafetyProfile.PRESERVE_JAVA,
                OptimizationGoal.LOWER_ESTIMATED_RUNTIME, work, 20_000, false, 17, List.of(), optIn);
    }
    private static MathematicalAnalysis.Analysis analyze(String source, long work, boolean optIn) {
        int start = source.indexOf("BigInteger bounded");
        return MathTestSupport.analyze(MathTestSupport.parse(source), source, options(work, optIn),
                new NullProgressMonitor(), start, source.indexOf("private static BigInteger") - start);
    }
    private static String apply(String source, MathematicalAnalysis.Analysis analysis) throws Exception {
        var document = new Document(source);
        var undo = analysis.newEdit().apply(document, TextEdit.CREATE_UNDO);
        String generated = document.get(); undo.apply(document); assertEquals(source, document.get());
        return generated;
    }
    private Method compile(String source) throws Exception {
        Path directory = Files.createTempDirectory(temporary, "barrett-source-");
        Path file = directory.resolve("Calculation.java"); Files.writeString(file, source, StandardCharsets.UTF_8);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "--release", "17", "-Xlint:all", "-Werror", "-d", directory.toString(), file.toString()), source);
        try (var loader = new URLClassLoader(new java.net.URL[]{directory.toUri().toURL()}, null)) {
            return loader.loadClass("Calculation").getMethod("compute", source.contains("compute(long") ? long.class : BigInteger.class);
        }
    }
    private static final class ObservedInteger extends BigInteger {
        private static final long serialVersionUID = 1L;
        int observations;
        ObservedInteger(long value) { super(Long.toString(value)); }
        @Override public BigInteger mod(BigInteger divisor) { observations++; return super.mod(divisor); }
        @Override public boolean equals(Object other) { return super.equals(other); }
        @Override public int hashCode() { return super.hashCode(); }
    }
}
