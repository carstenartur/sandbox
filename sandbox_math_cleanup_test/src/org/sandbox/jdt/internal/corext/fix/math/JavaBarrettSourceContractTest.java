/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;

import de.regelsuche.ast.VariableExpr;
import de.regelsuche.sdk.optimization.*;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.*;
import org.junit.jupiter.api.Test;

class JavaBarrettSourceContractTest {
    @Test void exactIntervalBoundaryIsDerivedAndTheFieldReadRemainsGuarded() {
        for (int modulus : new int[]{2, 8, 43, 57}) {
            String source = source(modulus);
            CompilationUnit unit = parse(source);
            try (var context = JavaSourceContext.open(unit, source, null, null, options())) {
                var kernel = JavaBarrettSource.resolve(unit, calls(unit).getFirst());
                assertNotNull(kernel, source);
                assertEquals(List.of("MODULUS"), kernel.constants().stream().map(IVariableBinding::getName).toList());
                BigInteger limit = BigInteger.valueOf(2L * modulus * modulus);
                var inputs = Map.of("x", NumericKind.BIG_INTEGER.type());
                var bounded = JavaExpressions.operation(NumericKind.BIG_INTEGER, NumericOperation.MOD,
                        new VariableExpr("x"), JavaExpressions.literal(limit));
                assertTrue(kernel.proves(unit, bounded, inputs), "[0, 2p^2-1] must be proved");
                var tooLarge = JavaExpressions.operation(NumericKind.BIG_INTEGER, NumericOperation.MOD,
                        new VariableExpr("x"), JavaExpressions.literal(limit.add(BigInteger.ONE)));
                assertFalse(kernel.proves(unit, tooLarge, inputs), "The upper endpoint 2p^2 is outside the theorem");
                assertFalse(kernel.proves(unit, new VariableExpr("x"), inputs));
                assertTrue(context.takeWork() >= 6_000, "Failed proofs consume the same reserved work");
            }
        }
    }

    @Test void instanceQualifiersAndUnknownBodiesDoNotBecomePureRemainders() {
        String source = source(43);
        for (String changed : List.of(source.replace("return reduce(input);", "return instance().reduce(input);")
                    .replace("private static BigInteger reduce", "static Calculation instance() { System.nanoTime(); return null; } private static BigInteger reduce"),
                source.replace("return residue;", "return value;"),
                source.replace("private static BigInteger reduce", "private synchronized static BigInteger reduce"))) {
            CompilationUnit unit = parse(changed);
            try (var context = JavaSourceContext.open(unit, changed, null, null, options())) {
                assertNull(JavaBarrettSource.resolve(unit, calls(unit).getFirst()));
                context.checkpoint().requireCurrent();
            }
        }
    }

    @Test void effectfulConstantSlotsAreNotFoldedAway() {
        String source = source(43).replace("class Calculation {", """
                class Calculation {
                    static final int SHIFT = 12, ZERO = 0, RECIPROCAL = 95;
                    static Calculation NULL; Calculation member;
                    static Calculation next() { throw new RuntimeException(); }
                """);
        for (String qualifier : List.of("next().", "NULL.member.", "NULL.")) {
            for (String changed : List.of(source.replace("shiftRight(12)", "shiftRight(" + qualifier + "SHIFT)"),
                    source.replace(">= 0", ">= " + qualifier + "ZERO"),
                    source.replace("valueOf(95)", "valueOf(" + qualifier + "RECIPROCAL)"))) {
                CompilationUnit unit = parse(changed);
                try (var context = JavaSourceContext.open(unit, changed, null, null, options())) {
                    assertNull(JavaBarrettSource.resolve(unit, calls(unit).getFirst()), changed);
                    context.checkpoint().requireCurrent();
                }
            }
        }
    }

    @Test void projectedRepeatedSourceSharesTheOrdinaryCostAccount() {
        String source = source(43).replace("return reduce(input);", """
                BigInteger bounded = input.mod(MODULUS);
                BigInteger first = reduce(bounded.multiply(bounded));
                BigInteger second = reduce(bounded.multiply(bounded));
                BigInteger third = reduce(bounded.multiply(bounded));
                BigInteger result = first.add(second).add(third);
                return result.mod(MODULUS);
                """);
        var unit = parse(source);
        try (var context = JavaSourceContext.open(unit, source, null, null, options())) {
            var extraction = new JavaComputationExtractor().extractRuntime(unit, source, options());
            var region = extraction.regions().stream().filter(r -> r.start() < source.indexOf("private static BigInteger"))
                    .max(java.util.Comparator.comparingInt(JavaComputationRegion::length)).orElseThrow();
            var request = new OptimizationRequest(region.plan(), region.trace(), options().kinds(),
                    ComputationOptimizer.SEMANTICS_REVISION, region.assumptions(), options().safety(), options().goal(),
                    options().optimizationBudget(2_000_000), CheckedPolicy.NONE);
            var ranking = new JavaCandidateRanking(request, region, options(), source);
            var prepared = ComputationOptimizer.prepare(region.plan());
            assertEquals(Set.of("MODULUS", "input"), region.receiverGuards());
            assertTrue(ranking.assessSource(region.plan(), prepared).runtimeWork()
                    < ranking.assess(region.plan(), prepared).runtimeWork(), "Source projection grants no free receiver checks");
            assertInstanceOf(VerificationResult.Verified.class,
                    new ComputationOptimizer().verify(request, region.plan(), () -> false));
            assertTrue(context.takeWork() > 0);
        }
    }

    @Test void factoryPowerUsesTheSameIndependentPostSelectionCostGate() {
        String source = source(43).replace("compute(BigInteger input) { return reduce(input); }", """
                compute(long operand) {
                    BigInteger input = BigInteger.valueOf(operand);
                    BigInteger bounded = input.mod(MODULUS);
                    BigInteger power2 = reduce(bounded.multiply(bounded));
                    BigInteger power3 = reduce(power2.multiply(bounded));
                    BigInteger power4 = reduce(power3.multiply(bounded));
                    BigInteger power5 = reduce(power4.multiply(bounded));
                    BigInteger power6 = reduce(power5.multiply(bounded));
                    BigInteger result = reduce(power6.multiply(bounded));
                    return result.mod(MODULUS);
                }
                """);
        var unit = parse(source);
        try (var context = JavaSourceContext.open(unit, source, null, null, options())) {
            var extraction = new JavaComputationExtractor().extractRuntime(unit, source, options());
            var region = extraction.regions().stream().filter(r -> r.start() < source.indexOf("private static BigInteger"))
                    .max(java.util.Comparator.comparingInt(JavaComputationRegion::length)).orElseThrow();
            var request = new OptimizationRequest(region.plan(), region.trace(), options().kinds(),
                    ComputationOptimizer.SEMANTICS_REVISION, region.assumptions(), options().safety(), options().goal(),
                    options().optimizationBudget(2_000_000), CheckedPolicy.NONE);
            var result = new ComputationOptimizer().optimize(request, () -> false, new JavaCandidateRanking(request, region, options(), source));
            var candidate = assertInstanceOf(OptimizationResult.Candidate.class, result);
            assertTrue(candidate.cost().estimatedRuntimeImprovement());
            assertTrue(candidate.cost().candidateCost().operationWork() >= candidate.cost().sourceCost().operationWork(),
                    "A word-cost improvement alone must not bypass the additional source operation/guard gate");
            assertTrue(context.takeWork() > 0);
        }
    }

    private static MathCleanUpOptions options() {
        return new MathCleanUpOptions(true, Set.of(NumericKind.BIG_INTEGER), SafetyProfile.PRESERVE_JAVA,
                OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 2_000_000, 20_000, false, 17, List.of(), true);
    }
    private static List<MethodInvocation> calls(CompilationUnit unit) {
        var calls = new ArrayList<MethodInvocation>();
        unit.accept(new ASTVisitor() {
            @Override public boolean visit(MethodInvocation call) {
                if (call.getName().getIdentifier().equals("reduce")) calls.add(call);
                return true;
            }
        });
        return calls;
    }
    private static CompilationUnit parse(String source) {
        var parser = ASTParser.newParser(AST.getJLSLatest());
        parser.setKind(ASTParser.K_COMPILATION_UNIT); parser.setSource(source.toCharArray());
        parser.setUnitName("Calculation.java"); parser.setEnvironment(new String[0], new String[0], null, true);
        parser.setResolveBindings(true);
        var compiler = new HashMap<String, String>(); JavaCore.setComplianceOptions("17", compiler);
        parser.setCompilerOptions(compiler);
        var unit = (CompilationUnit) parser.createAST(null);
        assertTrue(java.util.Arrays.stream(unit.getProblems()).noneMatch(problem -> problem.isError()), source);
        return unit;
    }
    private static String source(int modulus) {
        int shift = 2 * BigInteger.valueOf(modulus).bitLength();
        return """
                import java.math.BigInteger;
                class Calculation {
                    static final BigInteger MODULUS = BigInteger.valueOf(${modulus});
                    static BigInteger compute(BigInteger input) { return reduce(input); }
                    private static BigInteger reduce(BigInteger value) {
                        BigInteger quotient = value.multiply(BigInteger.valueOf(${reciprocal})).shiftRight(${shift});
                        BigInteger residue = value.subtract(quotient.multiply(MODULUS));
                        if (residue.compareTo(MODULUS) >= 0) residue = residue.subtract(MODULUS);
                        if (residue.compareTo(MODULUS) >= 0) residue = residue.subtract(MODULUS);
                        return residue;
                    }
                }
                """.replace("${modulus}", Integer.toString(modulus))
                        .replace("${reciprocal}", Long.toString((1L << shift) / modulus))
                        .replace("${shift}", Integer.toString(shift));
    }
}
