/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.junit.jupiter.api.Assertions.*;

import de.regelsuche.ast.Expr;
import de.regelsuche.ast.VariableExpr;
import de.regelsuche.sdk.optimization.*;
import de.regelsuche.search.program.JointComputationPlan;
import de.regelsuche.search.program.PreparedJointComputation;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.junit.jupiter.api.Test;

class JavaModularOperationCostTest {
    @Test void fusedModularProductUsesTheSameTwoJavaOperationsAsItsSource() {
        var fixture = fixture(4096);
        var emission = new JavaComputationEmitter().emit(fixture.candidate(), Map.of("x", "x", "p", "p"), Set.of(), 17);
        var parser = ASTParser.newParser(AST.getJLSLatest());
        parser.setKind(ASTParser.K_STATEMENTS);
        parser.setSource((emission.statements() + "return " + emission.outputValues().get("out") + ";").toCharArray());
        int[] calls = {0, 0};
        parser.createAST(null).accept(new ASTVisitor() {
            @Override public boolean visit(MethodInvocation invocation) {
                if (invocation.getName().getIdentifier().equals("multiply")) calls[0]++;
                if (invocation.getName().getIdentifier().equals("mod")) calls[1]++;
                return true;
            }
        });
        assertArrayEquals(new int[] {1, 1}, calls);
        var ranking = fixture.ranking();
        var source = ranking.assessSource(fixture.request().plan(), fixture.source());
        var candidate = ranking.assess(fixture.plan(), fixture.candidate());
        assertEquals(8, source.runtimeWork());
        assertEquals(8, candidate.runtimeWork(), "One fused SDK node still emits multiply followed by mod, at four units each");
    }

    @Test void sourceSpecificBoundsKeepTheIndependentWordCostModel() {
        for (int bits : new int[] {64, 2048}) {
            var fixture = fixture(bits);
            var ranking = fixture.ranking();
            var source = ranking.assessSource(fixture.request().plan(), fixture.source());
            var candidate = ranking.assess(fixture.plan(), fixture.candidate());
            assertEquals(NumericExecutionCost.estimateSource(fixture.request(), fixture.source()).orElseThrow().operationWork(),
                    source.runtimeWork());
            assertEquals(NumericExecutionCost.estimate(fixture.request(), fixture.candidate()).orElseThrow().operationWork(),
                    candidate.runtimeWork());
            assertTrue(candidate.runtimeWork() > 2, "Known operand widths must not collapse to structural call counts");
        }
    }

    @Test void firstCandidatePaysForSourcePreparationAndLaterCandidatesReuseItsReference() {
        var fixture = fixture(4096);
        var ranking = fixture.ranking();
        var eager = fixture(4096);
        var eagerSource = eager.ranking().assessSource(eager.request().plan(), eager.source());
        var eagerCandidate = eager.ranking().assess(eager.plan(), eager.candidate());
        var first = ranking.assess(fixture.plan(), fixture.candidate());
        assertEquals(eagerCandidate.score(), first.score());
        assertEquals(eagerCandidate.runtimeWork(), first.runtimeWork());
        assertEquals(eagerSource.work() + fixture.source().cost().inspectionWork() + eagerCandidate.work(),
                first.work(), "The first candidate pays for all completed source preparation and assessment");
        var later = ranking.assess(fixture.plan(), fixture.candidate());
        assertEquals(first.score(), later.score());
        assertEquals(first.runtimeWork(), later.runtimeWork());
        assertEquals(eager.ranking().assess(eager.plan(), eager.candidate()), later);
        assertTrue(later.work() < eagerCandidate.work(), "A repeated candidate pays only its remaining cache lookup work");
        ranking.assessSource(fixture.request().plan(), fixture.source());
        assertEquals(later, ranking.assess(fixture.plan(), fixture.candidate()));
    }

    private static Fixture fixture(int bits) {
        var x = new VariableExpr("x");
        var p = new VariableExpr("p");
        var inputs = Map.of("x", NumericKind.BIG_INTEGER.type(), "p", NumericKind.BIG_INTEGER.type());
        var original = plan(inputs, big(NumericOperation.MOD, big(NumericOperation.MULTIPLY, x, x), p));
        var replacement = plan(inputs, big(NumericOperation.MOD_MULTIPLY, x, x, p));
        var prepared = ComputationOptimizer.prepare(original);
        var trace = SourceEvaluationTrace.fromPrepared(prepared);
        var assumptions = Set.of(
                new SemanticAssumption(SemanticAssumption.Kind.BIG_INTEGER_BIT_LENGTH_BOUND, "x", Integer.toString(bits), "source bound"),
                new SemanticAssumption(SemanticAssumption.Kind.BIG_INTEGER_BIT_LENGTH_BOUND, "p", Integer.toString(bits), "source bound"),
                new SemanticAssumption(SemanticAssumption.Kind.POSITIVE, "p", "", "positive modulus"));
        var options = new MathCleanUpOptions(true, Set.of(NumericKind.BIG_INTEGER), SafetyProfile.PRESERVE_JAVA,
                OptimizationGoal.LOWER_ESTIMATED_RUNTIME, 100_000, 2000, false, 17, List.of(), true);
        var request = new OptimizationRequest(original, trace, options.kinds(), ComputationOptimizer.SEMANTICS_REVISION,
                assumptions, options.safety(), options.goal(), options.optimizationBudget(100_000), CheckedPolicy.NONE);
        String source = "return x.multiply(x).mod(p);";
        var region = new JavaComputationRegion(original, trace, List.of(), Map.of("x", "x", "p", "p"),
                assumptions, Set.of(), Set.of(), 0, source.length());
        return new Fixture(request, replacement, prepared, ComputationOptimizer.prepare(replacement),
                new JavaCandidateRanking(request, region, options, source));
    }

    private static JointComputationPlan plan(Map<String, de.regelsuche.search.program.ComputationBackend.Type> inputs, Expr expression) {
        return new JointComputationPlan(inputs, Map.of(),
                List.of(new JointComputationPlan.Output("out", NumericKind.BIG_INTEGER.type(), expression)));
    }

    private static Expr big(NumericOperation operation, Expr... operands) {
        return JavaExpressions.operation(NumericKind.BIG_INTEGER, operation, operands);
    }

    private record Fixture(OptimizationRequest request, JointComputationPlan plan, PreparedJointComputation source,
            PreparedJointComputation candidate, JavaCandidateRanking ranking) { }
}
