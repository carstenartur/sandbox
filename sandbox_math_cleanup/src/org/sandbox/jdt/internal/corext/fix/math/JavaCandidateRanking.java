/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import de.regelsuche.sdk.optimization.*;
import de.regelsuche.search.program.JointComputationPlan;
import de.regelsuche.search.program.PreparedJointComputation;
import java.util.List;
import de.regelsuche.ast.Expr;

/** Source-adapter ordering only. All selected values still require independent SDK proof. */
public final class JavaCandidateRanking implements CandidateRanking {
    private final OptimizationRequest request;
    private final JavaComputationRegion region;
    private final MathCleanUpOptions options;
    private final String original;
    private final boolean magnitudeModel;
    private final int originalLocals;
    private boolean sourceAssessed;
    private NumericExecutionCost.Estimate sourceEnvelope;
    private long sourceStructuralWork;
    private long sourceReductionBoundaries;
    private final java.util.Map<List<Expr>, Assessment> cached = new java.util.HashMap<>();
    public JavaCandidateRanking(OptimizationRequest request, JavaComputationRegion region, MathCleanUpOptions options, String source) {
        this.request = request; this.region = region; this.options = options;
        original = source.substring(region.start(), region.start() + region.length());
        originalLocals = options.goal() == OptimizationGoal.READABILITY ? locals(original) : 0;
        // The generic <4096 receiver safety ceiling is not an operand-size prediction.
        // Tighter source bounds support absolute costs. Otherwise only a source-relative
        // envelope may raise the structural candidate score; the ceiling is never a typical size.
        magnitudeModel = request.plan().inputs().entrySet().stream().filter(e -> e.getValue().equals(NumericKind.BIG_INTEGER.type()))
                .allMatch(e -> request.assumptions().stream().anyMatch(a -> a.kind() == SemanticAssumption.Kind.BIG_INTEGER_BIT_LENGTH_BOUND
                        && a.subject().equals(e.getKey()) && Integer.parseInt(a.parameter()) < 4096));
    }
    @Override public Assessment assess(JointComputationPlan plan, PreparedJointComputation prepared) {
        long referenceWork = 0;
        if (!sourceAssessed && !magnitudeModel && request.goal() == OptimizationGoal.LOWER_ESTIMATED_RUNTIME) {
            // The SDK may call assessSource only after frontier selection. Every
            // candidate must already use the same source-relative word envelope.
            var source = ComputationOptimizer.prepare(request.plan());
            var reference = assess(request.plan(), source, true);
            sourceAssessed = true;
            referenceWork = Math.addExact(source.cost().inspectionWork(), reference.work());
        }
        var result = assess(plan, prepared, false);
        return referenceWork == 0 ? result
                : new Assessment(result.score(), Math.addExact(referenceWork, result.work()), result.runtimeWork());
    }
    @Override public Assessment assessSource(JointComputationPlan plan, PreparedJointComputation prepared) {
        return assess(plan, prepared, true);
    }
    private Assessment assess(JointComputationPlan plan, PreparedJointComputation prepared, boolean source) {
        var resolved = plan.resolveOutputs();
        var prior = source ? null : cached.get(resolved.expressions());
        if (prior != null) return new Assessment(prior.score(), resolved.work() + resolved.expandedNodes(), prior.runtimeWork());
        var cost = prepared.cost();
        if (!source && prepared.nodes().stream().anyMatch(node -> !JavaBinaryFieldEmission.supported(node.expression())))
            return new Assessment(Long.MAX_VALUE / 16, resolved.work() + resolved.expandedNodes() + prepared.nodes().size(), Long.MAX_VALUE / 16);
        boolean bigInteger = prepared.nodes().stream().anyMatch(n -> n.type().equals(NumericKind.BIG_INTEGER.type()));
        var magnitude = !bigInteger || !magnitudeModel || request.goal() == OptimizationGoal.READABILITY ? java.util.Optional.<NumericExecutionCost.Estimate>empty()
                : source ? NumericExecutionCost.estimateSource(request, prepared) : NumericExecutionCost.estimate(request, prepared);
        boolean relative = bigInteger && !magnitudeModel && request.goal() == OptimizationGoal.LOWER_ESTIMATED_RUNTIME;
        var envelope = !relative || source && sourceAssessed ? java.util.Optional.<NumericExecutionCost.Estimate>empty()
                : source ? NumericExecutionCost.estimateSource(request, prepared) : NumericExecutionCost.estimate(request, prepared);
        long structuralWork = !region.fieldBindings().isEmpty() ? prepared.nodes().stream().mapToLong(node -> javaWork(node, relative)).sum()
                : relative ? prepared.nodes().stream().mapToLong(JavaCandidateRanking::structuralJavaWork).sum()
                : cost.operationWork();
        long adjustment = fieldAdjustment(prepared, source);
        long operations = magnitude.map(estimate -> Math.max(0, estimate.operationWork() + adjustment)).orElse(structuralWork);
        long storage = magnitude.map(NumericExecutionCost.Estimate::peakWords).orElse(cost.peakLiveStorage());
        if (source && magnitude.isEmpty()) {
            var nodeWork = new java.util.HashMap<Expr, Long>();
            prepared.nodes().forEach(node -> nodeWork.put(node.expression(), javaWork(node, relative)));
            long traced = request.sourceTrace().occurrences().stream().mapToLong(o -> nodeWork.getOrDefault(o.expression(), 1L)).sum();
            operations = Math.max(operations, traced);
        }
        long work = resolved.work() + resolved.expandedNodes() + 1L + prepared.nodes().size() * 12L
                + request.sourceTrace().occurrences().size() + request.assumptions().size() * (long)prepared.nodes().size();
        if (!region.fieldBindings().isEmpty()) work += prepared.nodes().size() * (32L + 4L * region.fieldBindings().size())
                + request.sourceTrace().occurrences().size();
        work += envelope.map(NumericExecutionCost.Estimate::inspectionWork).orElse(0L);
        if (relative) work += prepared.nodes().size();
        if (relative && source && !sourceAssessed) {
            sourceAssessed = true;
            sourceEnvelope = envelope.map(estimate -> new NumericExecutionCost.Estimate(Math.max(0, estimate.operationWork() + adjustment),
                    estimate.peakWords(), estimate.inspectionWork())).orElse(null);
            sourceStructuralWork = operations;
            for (var occurrence : request.sourceTrace().occurrences()) {
                work += 2;
                if (occurrence.evaluatedKind() == NumericKind.BIG_INTEGER && modularBoundary(occurrence.expression()))
                    sourceReductionBoundaries++;
            }
            // CandidateRanking permits clients to inspect a candidate before the source callback.
            // Those scores did not yet include the reference; never reuse them afterwards.
            work += cached.size();
            cached.clear();
        }
        String code = original;
        long captures = 0, captureWork = 0, addedLocals = 0;
        if (!source) {
            var emission = new JavaComputationEmitter().emit(prepared, region.inputNames(), region.reservedNames(), options.targetJava(),
                    java.util.Map.of(), java.util.Map.of(), region.fieldBindings());
            code = emission.statements() + String.join(";\n", emission.outputValues().values()); //$NON-NLS-1$
            // Source emission can duplicate an inlined operation. The scalar DAG alone misses that work.
            operations = Math.max(operations, RuntimeCalculationPolicy.arithmeticOperations(
                    emission.statements() + emission.outputValues().values().stream().map(v -> "return " + v + ";").collect(java.util.stream.Collectors.joining()))); //$NON-NLS-1$ //$NON-NLS-2$
            var plain = new OptimizationResult.CostAssessment(0, 0, 0, 0, cost, cost, false);
            var captured = JavaArrayCaptureCost.assess(region, emission, plain, request.goal());
            captures = request.goal() == OptimizationGoal.READABILITY ? 0 : captured.candidateScore();
            captureWork = captured.candidateCost().operationWork() - cost.operationWork();
            if (request.goal() == OptimizationGoal.READABILITY)
                addedLocals = Math.max(0, locals(emission.statements()) + region.arrayReads().size() - originalLocals);
        }
        if (!source && relative && sourceEnvelope != null && sourceEnvelope.operationWork() > 0 && envelope.isPresent()) {
            long candidateBoundaries = 0;
            for (var node : prepared.nodes()) {
                work += 2;
                if (node.type().equals(NumericKind.BIG_INTEGER.type()) && modularBoundary(node.expression()))
                    candidateBoundaries++;
            }
            // A direct modular-power-to-reduced-square conversion keeps its boundary.
            // Only add this advisory penalty when the candidate also removes authored
            // modular boundaries; equal counts do not prove unchanged boundary placement.
            // Normalize even when total word work falls: a fixed-power saving elsewhere
            // can otherwise hide the wider operands caused by a removed reduction.
            // The ratio may only raise the structural estimate, never grant an improvement.
            if (candidateBoundaries < sourceReductionBoundaries) {
                work += 8; // Bounded arithmetic on at most two signed-long magnitudes.
                operations = Math.max(operations, relativeOperationWork(sourceStructuralWork,
                        Math.max(0, envelope.orElseThrow().operationWork() + adjustment), sourceEnvelope.operationWork()));
            }
        }
        long runtimeWeight = request.goal() == OptimizationGoal.LOWER_ESTIMATED_RUNTIME ? 10 : 1;
        long storageWeight = request.goal() == OptimizationGoal.READABILITY ? 0 : request.goal() == OptimizationGoal.LOWER_ALLOCATION ? 10 : 1;
        long score = operations * runtimeWeight + storage * storageWeight
                + cost.retainedOutputStorage() * storageWeight + cost.outputBindings() + captures;
        if (!source) score += 7L * region.receiverGuards().size() * runtimeWeight;
        // Readability sees the actual emission before selecting an incumbent, including guard branches.
        if (request.goal() == OptimizationGoal.READABILITY)
            score = score * 8 + addedLocals + (!source && !region.receiverGuards().isEmpty() ? 10_000 : 0);
        var result = new Assessment(Math.min(Long.MAX_VALUE / 16, score), work + (source ? 0 : code.length() * 2L),
                operations + captureWork + (source ? 0 : 7L * region.receiverGuards().size()));
        if (!source && cached.size() < 1024) cached.put(resolved.expressions(), result);
        return result;
    }
    private long javaWork(PreparedJointComputation.Node node, boolean relative) {
        return JavaBinaryFieldEmission.field(node.expression()) ? JavaBinaryFieldEmission.work(node, region.fieldBindings())
                : relative ? structuralJavaWork(node) : node.operation() == null ? 0 : node.operation().work();
    }
    private long fieldAdjustment(PreparedJointComputation prepared, boolean source) {
        if (region.fieldBindings().isEmpty()) return 0;
        var adjustments = new java.util.HashMap<Expr, Long>();
        long nodes = 0;
        for (var node : prepared.nodes()) if (JavaBinaryFieldEmission.field(node.expression())) {
            long delta = JavaBinaryFieldEmission.work(node, region.fieldBindings()) - node.operation().work();
            nodes += delta; adjustments.put(node.expression(), delta);
        }
        if (!source) return nodes;
        long trace = request.sourceTrace().occurrences().stream().mapToLong(o -> adjustments.getOrDefault(o.expression(), 0L)).sum();
        // A mixed BigInteger estimate may have selected either its DAG or trace
        // envelope. Taking the smaller correction cannot inflate source savings.
        return Math.min(nodes, trace);
    }
    /** The Java emitter spells a fused residue product as multiply followed by mod. */
    private static long structuralJavaWork(PreparedJointComputation.Node node) {
        if (node.operation() == null) return 0;
        if (node.type().equals(NumericKind.BIG_INTEGER.type())
                && JavaExpressions.operationOf(node.expression()).orElse(null) == NumericOperation.MOD_MULTIPLY)
            return 2L * de.regelsuche.math.algorithms.modular.ModularOperationCosts.ARITHMETIC_WORK;
        return node.operation().work();
    }
    private static boolean modularBoundary(Expr expression) {
        var operation = JavaExpressions.operationOf(expression).orElse(null);
        return operation == NumericOperation.MOD || operation == NumericOperation.REMAINDER
                || operation == NumericOperation.MOD_POW || operation == NumericOperation.MOD_MULTIPLY
                || operation == NumericOperation.MOD_INVERSE;
    }
    static long relativeOperationWork(long sourceWork, long candidateEnvelope, long originalEnvelope) {
        var numerator = java.math.BigInteger.valueOf(sourceWork).multiply(java.math.BigInteger.valueOf(candidateEnvelope));
        var denominator = java.math.BigInteger.valueOf(originalEnvelope);
        return numerator.add(denominator.subtract(java.math.BigInteger.ONE)).divide(denominator)
                .min(java.math.BigInteger.valueOf(Long.MAX_VALUE / 160)).longValueExact();
    }
    private static int locals(String statements) {
        var parser = org.eclipse.jdt.core.dom.ASTParser.newParser(org.eclipse.jdt.core.dom.AST.getJLSLatest());
        parser.setKind(org.eclipse.jdt.core.dom.ASTParser.K_STATEMENTS); parser.setSource(statements.toCharArray());
        int[] count = {0};
        parser.createAST(null).accept(new org.eclipse.jdt.core.dom.ASTVisitor() {
            @Override public boolean visit(org.eclipse.jdt.core.dom.VariableDeclarationFragment declaration) { count[0]++; return true; }
        });
        return count[0];
    }
}
