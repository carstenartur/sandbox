/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
import static de.regelsuche.sdk.optimization.JavaExpressions.operation;
import static de.regelsuche.sdk.optimization.NumericKind.INT;
import static de.regelsuche.sdk.optimization.NumericOperation.ADD;
import static de.regelsuche.sdk.optimization.NumericOperation.MULTIPLY;

import java.util.List;
import java.util.Map;
import java.util.Set;

import de.regelsuche.ast.VariableExpr;
import de.regelsuche.sdk.optimization.CancellationToken;
import de.regelsuche.sdk.optimization.CheckedPolicy;
import de.regelsuche.sdk.optimization.ComputationOptimizer;
import de.regelsuche.sdk.optimization.OptimizationBudget;
import de.regelsuche.sdk.optimization.OptimizationGoal;
import de.regelsuche.sdk.optimization.OptimizationRequest;
import de.regelsuche.sdk.optimization.OptimizationResult;
import de.regelsuche.sdk.optimization.SafetyProfile;
import de.regelsuche.sdk.optimization.SourceEvaluationTrace;
import de.regelsuche.sdk.optimization.VerificationResult;
import de.regelsuche.search.program.JointComputationPlan;

public final class VerifiedJavaArithmetic {
    public static void main(String[] args) {
        verifyCandidate();
        checkIntegerTriples();
        showFloatingPointCounterexample();
    }

    private static void verifyCandidate() {
        var x = new VariableExpr("x");
        var y = new VariableExpr("y");
        var z = new VariableExpr("z");
        var original = operation(INT, ADD, operation(INT, MULTIPLY, x, y), operation(INT, MULTIPLY, x, z));
        var type = INT.type();
        var plan = new JointComputationPlan(Map.of("x", type, "y", type, "z", type), Map.of(),
                List.of(new JointComputationPlan.Output("answer", type, original)));
        var request = new OptimizationRequest(plan, SourceEvaluationTrace.fromPlan(plan),
                Set.of(INT), ComputationOptimizer.SEMANTICS_REVISION, Set.of(), SafetyProfile.PRESERVE_JAVA,
                OptimizationGoal.LOWER_ESTIMATED_RUNTIME, OptimizationBudget.DEFAULT, CheckedPolicy.NONE);
        var optimizer = new ComputationOptimizer();
        var result = optimizer.optimize(request, CancellationToken.NONE);
        if (!(result instanceof OptimizationResult.Candidate candidate)) {
            throw new AssertionError(result);
        }
        var expected = operation(INT, MULTIPLY, x, operation(INT, ADD, y, z));
        if (!candidate.plan().outputExpressions().equals(List.of(expected))) {
            throw new AssertionError(candidate.plan().outputExpressions());
        }
        var proof = optimizer.reverify(request, candidate, CancellationToken.NONE);
        if (!(proof instanceof VerificationResult.Verified)) {
            throw new AssertionError(proof);
        }
        System.out.println("Verified int candidate: x * (y + z)");
    }

    private static void checkIntegerTriples() {
        int[] values = { Integer.MIN_VALUE, -2, -1, 0, 1, 2, Integer.MAX_VALUE };
        int count = 0;
        for (int x : values) {
            for (int y : values) {
                for (int z : values) {
                    if (x * y + x * z != x * (y + z)) {
                        throw new AssertionError(List.of(x, y, z));
                    }
                    count++;
                }
            }
        }
        if (count != 343) {
            throw new AssertionError(count);
        }
        System.out.println("Matching int triples: " + count);
    }

    private static void showFloatingPointCounterexample() {
        double x = Double.MAX_VALUE, y = 2.0, z = -2.0;
        double original = x * y + x * z;
        double factored = x * (y + z);
        if (!Double.isNaN(original) || Double.compare(factored, 0.0) != 0) {
            throw new AssertionError(List.of(original, factored));
        }
        System.out.println("double: " + original + " vs " + factored);
    }
}
