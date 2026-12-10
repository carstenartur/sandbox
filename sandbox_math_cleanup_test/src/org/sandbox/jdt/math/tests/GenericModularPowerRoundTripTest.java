/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.math.tests;

import static org.junit.jupiter.api.Assertions.*;

import de.regelsuche.sdk.optimization.ComputationExplanations.PlanView;
import de.regelsuche.sdk.optimization.JavaExpressions;
import de.regelsuche.sdk.optimization.NumericKind;
import de.regelsuche.sdk.optimization.NumericOperation;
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

/** Ordinary Java operations enter the general optimizer; compiled Java supplies the semantic oracle. */
class GenericModularPowerRoundTripTest {
    @TempDir Path temporary;

    @Test void ordinaryProductsFindShorterCheckedPowersAndPreserveBothOutputs() throws Exception {
        for (String source : List.of(source(), source().replace("power", "stage")
                .replace("modulus", "ring").replace("input", "operand"))) {
            var analysis = analyze(source);
            assertTrue(analysis.changed(), analysis.diagnostics().toString());
            var powers = analysis.evidence().stream().filter(region -> region.explanation() != null
                    && products(region.explanation().verified().original()) >= 6).toList();
            assertEquals(1, powers.size(), analysis.diagnostics().toString());
            var region = powers.getFirst();
            var explanation = region.explanation().verified();
            assertTrue(products(explanation.replacement()) <= 4, explanation.replacement().toString());
            assertTrue(region.cost().estimatedRuntimeImprovement());
            assertTrue(region.proof().proofMethods().contains("AFFINE_MODULAR_NORMAL_FORM"));
            System.out.println("GENERIC_POWER_MODEL exponent=7 sourceScore=" + region.cost().sourceScore()
                    + " candidateScore=" + region.cost().candidateScore()
                    + " sourceProducts=" + products(explanation.original())
                    + " candidateProducts=" + products(explanation.replacement()));
            String generated = applyAndUndo(source, analysis);
            assertFalse(generated.contains("de.regelsuche"), generated);
            compare(compile(source), compile(generated), 7);
        }
    }

    @Test void runtimeFallbackRetainsNullsInvalidModuliAndVirtualCalls() throws Exception {
        String source = source();
        var analysis = analyze(source);
        assertTrue(analysis.changed(), analysis.diagnostics().toString());
        Method before = compile(source), after = compile(applyAndUndo(source, analysis));
        for (BigInteger[] input : new BigInteger[][] {
                {null, BigInteger.valueOf(35)}, {BigInteger.TWO, null},
                {BigInteger.TWO, BigInteger.ZERO}, {BigInteger.TWO, BigInteger.valueOf(-7)}
        }) {
            Throwable original = failure(before, input[0], input[1]);
            Throwable generated = failure(after, input[0], input[1]);
            assertEquals(original.getClass(), generated.getClass());
            assertEquals(original.getMessage(), generated.getMessage());
        }
        var originalInput = new ObservedInteger(5);
        var generatedInput = new ObservedInteger(5);
        assertArrayEquals(invoke(before, originalInput, BigInteger.valueOf(35)),
                invoke(after, generatedInput, BigInteger.valueOf(35)));
        assertTrue(originalInput.products > 0);
        assertEquals(originalInput.products, generatedInput.products,
                "Exact-class guards must keep subclass arithmetic on the original path");
    }

    @Test void largeOpaqueModPowDoesNotAcquireAnUnqualifiedJavaReplacement() throws Exception {
        String source = """
                import java.math.BigInteger;
                public class Calculation {
                    public static BigInteger[] compute(BigInteger input, BigInteger modulus) {
                        BigInteger result = input.modPow(BigInteger.valueOf(254), modulus);
                        return new BigInteger[] {result};
                    }
                }
                """;
        var analysis = analyze(source);
        assertFalse(analysis.changed(), analysis.diagnostics().toString());
        assertEquals(source, applyAndUndo(source, analysis));
    }

    @Test void retainedFourteenProductCaseFindsACheckedCandidateWithinTheSameBudget() throws Exception {
        String source = source(15);
        var analysis = analyze(source);
        System.out.println("RETAINED_FOURTEEN_PRODUCT_CASE workBudget=2000000 changed=" + analysis.changed()
                + " diagnostics=" + analysis.diagnostics().stream().map(diagnostic -> diagnostic.code()).toList());
        // The retained initial run exhausted this same bound before the source
        // envelope was available during frontier selection.
        assertTrue(analysis.changed(), analysis.diagnostics().toString());
        String generated = applyAndUndo(source, analysis);
        assertFalse(analysis.evidence().isEmpty());
        assertTrue(analysis.evidence().stream().allMatch(region -> region.cost().estimatedRuntimeImprovement()));
        compare(compile(source), compile(generated), 15);
    }

    @Test void insufficientWorkRetainsTheOriginalInsteadOfApplyingAnUncheckedPower() throws Exception {
        String source = source(15);
        var analysis = analyze(source, 1_000L);
        assertFalse(analysis.changed(), analysis.diagnostics().toString());
        assertTrue(analysis.evidence().isEmpty());
        assertEquals(source, applyAndUndo(source, analysis));
    }

    private static String source() { return source(7); }

    private static String source(int lastExponent) {
        var source = new StringBuilder("""
                import java.math.BigInteger;
                public class Calculation {
                    public static BigInteger[] compute(BigInteger input, BigInteger modulus) {
                        BigInteger power2 = input.multiply(input).mod(modulus);
                """);
        for (int exponent = 3; exponent <= lastExponent; exponent++) source.append("        BigInteger power")
                .append(exponent).append(" = power").append(exponent - 1).append(".multiply(input).mod(modulus);\n");
        return source.append("        return new BigInteger[] {power").append(lastExponent)
                .append(", power3};\n    }\n}\n").toString();
    }

    private static MathematicalAnalysis.Analysis analyze(String source) { return analyze(source, 2_000_000L); }

    private static MathematicalAnalysis.Analysis analyze(String source, long workBudget) {
        var options = new MathCleanUpOptions(true, Set.of(NumericKind.BIG_INTEGER), SafetyProfile.PRESERVE_JAVA,
                OptimizationGoal.LOWER_ESTIMATED_RUNTIME, workBudget, 20_000, false, 17, List.of(), true);
        return MathTestSupport.analyze(MathTestSupport.parse(source), source, options, new NullProgressMonitor(), -1, 0);
    }

    private static long products(PlanView plan) {
        return plan.steps().stream().filter(step -> JavaExpressions.operationOf(step.expression())
                .filter(operation -> operation == NumericOperation.MULTIPLY || operation == NumericOperation.MOD_MULTIPLY)
                .isPresent()).count();
    }

    private static String applyAndUndo(String source, MathematicalAnalysis.Analysis analysis) throws Exception {
        var document = new Document(source);
        var undo = analysis.newEdit().apply(document, TextEdit.CREATE_UNDO);
        String generated = document.get();
        undo.apply(document);
        assertEquals(source, document.get());
        return generated;
    }

    private static void compare(Method before, Method after, int exponent) throws Exception {
        for (int modulus : new int[] {1, 2, 7, 8, 35, 101}) for (int input = -35; input <= 35; input++) {
            BigInteger base = BigInteger.valueOf(input), ring = BigInteger.valueOf(modulus);
            check(before, after, base, ring, exponent);
        }
        BigInteger large = BigInteger.ONE.shiftLeft(127).subtract(BigInteger.ONE).multiply(BigInteger.valueOf(3));
        for (BigInteger base : List.of(BigInteger.ONE.shiftLeft(100), large, large.negate(), large.add(BigInteger.TWO)))
            check(before, after, base, large, exponent);
    }

    private static void check(Method before, Method after, BigInteger base, BigInteger modulus, int exponent) throws Exception {
        BigInteger[] expected = {base.modPow(BigInteger.valueOf(exponent), modulus), base.modPow(BigInteger.valueOf(3), modulus)};
        assertArrayEquals(expected, invoke(before, base, modulus), "Original source: " + base + " mod " + modulus);
        assertArrayEquals(expected, invoke(after, base, modulus), "Generated source: " + base + " mod " + modulus);
    }

    private static BigInteger[] invoke(Method method, BigInteger base, BigInteger modulus) throws Exception {
        return (BigInteger[]) method.invoke(null, base, modulus);
    }

    private static Throwable failure(Method method, BigInteger base, BigInteger modulus) {
        return assertThrows(InvocationTargetException.class, () -> invoke(method, base, modulus)).getCause();
    }

    private Method compile(String source) throws Exception {
        Path directory = Files.createTempDirectory(temporary, "modular-powers-");
        Path file = directory.resolve("Calculation.java");
        Files.writeString(file, source, StandardCharsets.UTF_8);
        assertNotNull(ToolProvider.getSystemJavaCompiler(), "A full JDK is required");
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "--release", "17", "-Xlint:all", "-Werror", "-d", directory.toString(), file.toString()), source);
        try (var loader = new URLClassLoader(new java.net.URL[] {directory.toUri().toURL()}, null)) {
            return loader.loadClass("Calculation").getMethod("compute", BigInteger.class, BigInteger.class);
        }
    }

    private static final class ObservedInteger extends BigInteger {
        private static final long serialVersionUID = 1L;
        int products;
        ObservedInteger(long value) { super(Long.toString(value)); }
        @Override public BigInteger multiply(BigInteger other) { products++; return super.multiply(other); }
        // The observation counter does not change BigInteger's numeric value semantics.
        @Override public boolean equals(Object other) { return super.equals(other); }
        @Override public int hashCode() { return super.hashCode(); }
    }
}
