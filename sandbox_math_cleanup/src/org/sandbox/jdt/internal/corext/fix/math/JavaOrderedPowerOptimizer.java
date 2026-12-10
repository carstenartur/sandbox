/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jdt.core.dom.*;
import de.regelsuche.math.algorithms.power.OrderedPowerTrace;
import de.regelsuche.sdk.optimization.*;
import de.regelsuche.sdk.optimization.power.OrderedPowerSdk;

/** Public loop specialization with the exact original effectful operation trace. */
final class JavaOrderedPowerOptimizer {
    private static final String SCHEMA = "ordered-power-trace/1"; //$NON-NLS-1$
    private static final int MAX_AUTOMATIC_RUNS = 16;
    private JavaOrderedPowerOptimizer() { }

    static void optimize(CompilationUnit ast, String source, MathCleanUpOptions options, IProgressMonitor monitor,
            int selectionOffset, int selectionLength, Map<String, String> compiler,
            MathematicalAnalysis.SourceEnvironment environment, List<MathematicalAnalysis.Replacement> replacements,
            List<MathematicalAnalysis.VerifiedRegion> evidence, List<MathematicalAnalysis.Diagnostic> diagnostics,
            JavaValueSourceSummary.Work work) {
        optimize(ast, source, options, monitor, selectionOffset, selectionLength, compiler, environment, replacements, evidence, diagnostics, work, false);
    }
    static void optimize(CompilationUnit ast, String source, MathCleanUpOptions options, IProgressMonitor monitor,
            int selectionOffset, int selectionLength, Map<String, String> compiler,
            MathematicalAnalysis.SourceEnvironment environment, List<MathematicalAnalysis.Replacement> replacements,
            List<MathematicalAnalysis.VerifiedRegion> evidence, List<MathematicalAnalysis.Diagnostic> diagnostics,
            JavaValueSourceSummary.Work work, boolean candidateOnly) {
        if (!options.mathematicalOptIn() || !options.kinds().contains(NumericKind.BIG_INTEGER)
                || options.goal() != OptimizationGoal.LOWER_ESTIMATED_RUNTIME) return;
        try {
            JavaSourceContext.valueWork(ast, work);
            for (Object type : ast.types()) if (type instanceof TypeDeclaration owner) {
                for (MethodDeclaration method : owner.getMethods()) {
                    work.charge(1);
                    if (method.getBody() == null || method.resolveBinding() == null) continue;
                    int offset = method.getBody().getStartPosition(), length = method.getBody().getLength();
                    if (selectionOffset >= 0 && !overlap(offset, length, selectionOffset, Math.max(1, selectionLength))) continue;
                    if (replacements.stream().anyMatch(edit -> overlap(offset, length, edit.offset(), edit.length()))) continue;
                    try {
                        var loop = JavaFixedPowerSource.recognizeOrdered(ast, method.resolveBinding(), work);
                        var constants = new LinkedHashSet<BigInteger>();
                        owner.accept(new ASTVisitor() {
                            @Override public void preVisit(ASTNode node) { work.charge(1); }
                            @Override public boolean visit(MethodInvocation call) {
                                if (call.resolveMethodBinding() != null && call.arguments().size() == 1
                                        && call.resolveMethodBinding().getMethodDeclaration().isEqualTo(loop.power())) {
                                    try {
                                        BigInteger value = JavaFixedPowerConstant.derive(ast, (Expression)call.arguments().getFirst(), work);
                                        if (value.bitLength() >= 16 && value.bitLength() <= 1024 && value.signum() > 0 && constants.size() < 4)
                                            constants.add(value);
                                    } catch (IllegalArgumentException unavailable) { work.check(); }
                                }
                                return true;
                            }
                        });
                        if (constants.isEmpty()) continue;
                        var plans = new ArrayList<OrderedPowerTrace.Plan>();
                        for (BigInteger exponent : constants) {
                            var result = OrderedPowerSdk.specialize(exponent, work.budget(Math.min(50_000, work.remaining()), options), work.token());
                            work.charge(result.work());
                            if (result.verified().isEmpty()) throw unavailable();
                            plans.add(result.verified().orElseThrow().plan());
                        }
                        if (!candidateOnly && plans.stream().mapToInt(plan -> plan.runs().size()).sum() > MAX_AUTOMATIC_RUNS) {
                            diagnostics.add(new MathematicalAnalysis.Diagnostic("ORDERED_POWER_EXPANSION_LIMIT", //$NON-NLS-1$
                                "Exact trace is available for explicit measurement; automatic selection limits the generated loop bodies to 16", //$NON-NLS-1$
                                offset, length, MathematicalAnalysis.Stage.COST));
                            continue;
                        }
                        String original = text(source, method.getBody());
                        String replacement = emit(source, method, loop, plans);
                        work.charge(replacement.length());
                        String generated = source.substring(0, offset) + replacement + source.substring(offset + length);
                        work.charge(generated.length());
                        var parsed = MathematicalAnalysis.checkGeneratedSource(ast, source, generated, compiler,
                            options.targetJava(), monitor, environment, offset, length, replacement.length());
                        var sourcePlan = new JavaSourceRewritePlan("Source.java", JavaComputationTask.hash(source), source.length(), //$NON-NLS-1$
                            offset, length, List.of(), List.of(), Map.of(),
                            List.of(new JavaSourceRewritePlan.Change(offset, length, JavaComputationTask.hash(original), replacement)));
                        var proposed = new MathematicalAnalysis.VerifiedRegion(offset, length, null, null, original, replacement, null, sourcePlan);
                        long verificationStart = work.used;
                        verifyCombined(ast, parsed, generated, proposed, List.of(), options, work);
                        var absent = new SourceEvaluationTrace(List.of());
                        var proof = new VerificationEvidence(SCHEMA, ComputationOptimizer.SEMANTICS_REVISION,
                            "ordered-power-source-replay/1", "exact-binary-call-trace/1", JavaComputationTask.hash(original), //$NON-NLS-1$ //$NON-NLS-2$
                            JavaComputationTask.hash(replacement), JavaComputationTask.hash(original),
                            JavaComputationTask.hash(constants.toString()), options.safety(), CheckedPolicy.NONE,
                            new RuntimeObligations(RuntimeObligations.GuardKind.NONE, absent, absent, false, false, false, 0, 0),
                            List.of("EXACT_CALL_ORDER_AND_COUNT", "FINAL_SQUARE_RETAINED", "EXACT_JDK_EXPONENT_GUARD", "ORIGINAL_FALLBACK"), work.used - verificationStart); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                        var region = new MathematicalAnalysis.VerifiedRegion(offset, length, proof, null, original, replacement, null, sourcePlan);
                        replacements.add(new MathematicalAnalysis.Replacement(offset, length, replacement,
                            "Specialized public exponent; exact multiplication and square call order, counts, identity and fallback")); //$NON-NLS-1$
                        evidence.add(region);
                    } catch (IllegalArgumentException unsupported) {
                        work.check(); // Exhaustion cannot be mistaken for an unsupported source shape.
                    }
                }
            }
        } catch (IllegalArgumentException unavailable) {
            diagnostics.add(new MathematicalAnalysis.Diagnostic("ORDERED_POWER_UNAVAILABLE", unavailable.getMessage(), //$NON-NLS-1$
                0, source.length(), MathematicalAnalysis.Stage.SOURCE));
        } finally { JavaSourceContext.valueWork(ast, null); }
    }

    private static String emit(String source, MethodDeclaration method, JavaFixedPowerSource.Loop loop,
            List<OrderedPowerTrace.Plan> plans) {
        List<?> statements = method.getBody().statements();
        int prefix = statements.size() - 4;
        var result = declaration(statements.get(prefix)); var base = declaration(statements.get(prefix + 1));
        String resultName = result.getName().getIdentifier(), baseName = base.getName().getIdentifier();
        String exponent = ((SingleVariableDeclaration)method.parameters().getFirst()).getName().getIdentifier();
        var originalLoop = (ForStatement)statements.get(prefix + 2);
        var counter = (VariableDeclarationFragment)((VariableDeclarationExpression)originalLoop.initializers().getFirst()).fragments().getFirst();
        String index = counter.getName().getIdentifier();
        StringBuilder added = new StringBuilder("\n// Mathematics ordered power: every original operation, including the final square.\n"); //$NON-NLS-1$
        for (var plan : plans) {
            added.append("if (").append(guard(exponent, plan.exponent())).append(") {\n") //$NON-NLS-1$ //$NON-NLS-2$
                .append(text(source, (ASTNode)statements.get(prefix))).append('\n')
                .append(text(source, (ASTNode)statements.get(prefix + 1))).append('\n');
            for (var run : plan.runs()) {
                added.append("for (int ").append(index).append(" = 0; ").append(index).append(" < ") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                    .append(run.repetitions()).append("; ++").append(index).append(") {\n"); //$NON-NLS-1$ //$NON-NLS-2$
                if (run.multiply()) added.append(resultName).append(" = ").append(resultName).append('.') //$NON-NLS-1$
                    .append(loop.multiplication().getName()).append('(').append(baseName).append(");\n"); //$NON-NLS-1$
                added.append(baseName).append(" = ").append(baseName).append('.').append(loop.square().getName()).append("();\n}\n"); //$NON-NLS-1$ //$NON-NLS-2$
            }
            added.append("return ").append(resultName).append(";\n}\n"); //$NON-NLS-1$ //$NON-NLS-2$
        }
        int insert = ((ASTNode)statements.get(prefix)).getStartPosition();
        int start = method.getBody().getStartPosition(), end = start + method.getBody().getLength();
        return source.substring(start, insert) + added + source.substring(insert, end);
    }

    static boolean isRegion(MathematicalAnalysis.VerifiedRegion region) {
        return region.proof() != null && SCHEMA.equals(region.proof().schemaRevision());
    }

    /** Independently extracts emitted calls and loop counts; a fresh envelope hash is insufficient. */
    static void verifyCombined(CompilationUnit before, CompilationUnit after, String source,
            MathematicalAnalysis.VerifiedRegion region, List<MathematicalAnalysis.Replacement> edits,
            MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        int start = region.offset();
        for (var edit : edits) {
            work.charge(1);
            if (edit.offset() < region.offset() || edit.offset() == region.offset() && edit.length() == 0)
                start += edit.replacement().length() - edit.length();
        }
        require(start >= 0 && start + region.replacement().length() <= source.length()
            && source.startsWith(region.replacement(), start));
        MethodDeclaration original = enclosing(before, region.offset());
        MethodDeclaration rewritten = enclosing(after, start);
        if (original == null || rewritten == null) throw unavailable();
        require(original.resolveBinding() != null
            && original.resolveBinding().getMethodDeclaration().isEqualTo(rewritten.resolveBinding()));
        JavaSourceContext.valueWork(before, work);
        var loop = JavaFixedPowerSource.recognizeOrdered(before, original.resolveBinding(), work);
        List<?> oldStatements = original.getBody().statements(), statements = rewritten.getBody().statements();
        int prefix = oldStatements.size() - 4, extra = statements.size() - oldStatements.size();
        require(extra > 0 && extra <= 4);
        for (int i = 0; i < oldStatements.size(); i++) {
            work.charge(1);
            ASTNode old = (ASTNode)oldStatements.get(i), now = (ASTNode)statements.get(i < prefix ? i : i + extra);
            require(old.subtreeMatch(new ASTMatcher(), now));
        }
        var exponent = ((SingleVariableDeclaration)rewritten.parameters().getFirst()).resolveBinding();
        require(exponent != null && !exponent.getType().isFromSource() && JavaValueSourceSummary.big(exponent.getType()));
        for (int i = prefix; i < prefix + extra; i++) {
            work.charge(1);
            require(statements.get(i) instanceof IfStatement);
            var branch = (IfStatement)statements.get(i);
            require(branch.getElseStatement() == null && branch.getThenStatement() instanceof Block);
            var digits = new ArrayList<String>();
            branch.getExpression().accept(new ASTVisitor() {
                @Override public void preVisit(ASTNode node) { work.charge(1); }
                @Override public boolean visit(StringLiteral literal) { digits.add(literal.getLiteralValue()); return true; }
            });
            require(digits.size() == 1 && digits.getFirst().length() <= 1234);
            BigInteger expected = new BigInteger(digits.getFirst());
            require(text(source, branch.getExpression()).equals(guard(exponent.getName(), expected)));
            var body = ((Block)branch.getThenStatement()).statements();
            require(body.size() >= 3 && body.size() <= 1027);
            var result = declaration(body.get(0)); var base = declaration(body.get(1));
            require(result.getInitializer() instanceof SimpleName && loop.identity().isEqualTo(JavaValueSourceSummary.variable(result.getInitializer()))
                && base.getInitializer() instanceof ThisExpression self && self.getQualifier() == null);
            require(result.resolveBinding().getType().isEqualTo(loop.power().getDeclaringClass())
                && base.resolveBinding().getType().isEqualTo(loop.power().getDeclaringClass()));
            var runs = new ArrayList<OrderedPowerTrace.Run>();
            for (int j = 2; j < body.size() - 1; j++) {
                work.charge(1); require(body.get(j) instanceof ForStatement);
                var counted = (ForStatement)body.get(j);
                require(counted.initializers().size() == 1 && counted.updaters().size() == 1
                    && counted.initializers().getFirst() instanceof VariableDeclarationExpression
                    && counted.getExpression() instanceof InfixExpression && counted.getBody() instanceof Block);
                var init = (VariableDeclarationExpression)counted.initializers().getFirst();
                require(init.fragments().size() == 1);
                var index = (VariableDeclarationFragment)init.fragments().getFirst();
                require(index.resolveBinding() != null && "int".equals(index.resolveBinding().getType().getName()) //$NON-NLS-1$
                    && Integer.valueOf(0).equals(index.getInitializer().resolveConstantExpressionValue()));
                var condition = (InfixExpression)counted.getExpression();
                require(condition.getOperator() == InfixExpression.Operator.LESS && !condition.hasExtendedOperands()
                    && same(condition.getLeftOperand(), index.resolveBinding()) && condition.getRightOperand() instanceof NumberLiteral
                    && condition.getRightOperand().resolveConstantExpressionValue() instanceof Integer);
                int count = (Integer)condition.getRightOperand().resolveConstantExpressionValue();
                require(counted.updaters().getFirst() instanceof PrefixExpression);
                var increment = (PrefixExpression)counted.updaters().getFirst();
                require(increment.getOperator() == PrefixExpression.Operator.INCREMENT && same(increment.getOperand(), index.resolveBinding()));
                var operations = ((Block)counted.getBody()).statements();
                require(operations.size() == 1 || operations.size() == 2);
                boolean product = operations.size() == 2;
                if (product) replayOperation(operations.getFirst(), result.resolveBinding(), base.resolveBinding(), loop.multiplication());
                replayOperation(operations.getLast(), base.resolveBinding(), null, loop.square());
                runs.add(new OrderedPowerTrace.Run(product, count));
            }
            require(body.getLast() instanceof ReturnStatement && same(((ReturnStatement)body.getLast()).getExpression(), result.resolveBinding()));
            var replay = OrderedPowerSdk.verify(expected, new OrderedPowerTrace.Plan(expected, runs),
                work.budget(Math.min(50_000, work.remaining()), options), work.token());
            work.charge(replay.work()); require(replay.verified().isPresent());
        }
    }

    private static void replayOperation(Object statement, IVariableBinding target, IVariableBinding argument, IMethodBinding operation) {
        require(statement instanceof ExpressionStatement && ((ExpressionStatement)statement).getExpression() instanceof Assignment);
        var assignment = (Assignment)((ExpressionStatement)statement).getExpression();
        require(assignment.getOperator() == Assignment.Operator.ASSIGN && same(assignment.getLeftHandSide(), target)
            && assignment.getRightHandSide() instanceof MethodInvocation);
        var call = (MethodInvocation)assignment.getRightHandSide();
        require(same(call.getExpression(), target) && call.resolveMethodBinding() != null
            && operation.getMethodDeclaration().isEqualTo(call.resolveMethodBinding().getMethodDeclaration())
            && call.arguments().size() == (argument == null ? 0 : 1));
        if (argument != null) require(same((Expression)call.arguments().getFirst(), argument));
    }

    private static MethodDeclaration enclosing(CompilationUnit ast, int position) {
        for (Object type : ast.types()) if (type instanceof TypeDeclaration owner)
            for (MethodDeclaration method : owner.getMethods()) if (method.getBody() != null
                    && method.getBody().getStartPosition() == position) return method;
        return null;
    }
    private static VariableDeclarationFragment declaration(Object statement) {
        require(statement instanceof VariableDeclarationStatement);
        var local = (VariableDeclarationStatement)statement;
        require(local.fragments().size() == 1 && local.fragments().getFirst() instanceof VariableDeclarationFragment);
        var fragment = (VariableDeclarationFragment)local.fragments().getFirst();
        require(fragment.resolveBinding() != null && fragment.getInitializer() != null); return fragment;
    }
    private static String guard(String parameter, BigInteger exponent) {
        return parameter + " != null && " + parameter + ".getClass() == java.math.BigInteger.class && " //$NON-NLS-1$ //$NON-NLS-2$
            + parameter + ".equals(new java.math.BigInteger(\"" + exponent + "\"))"; //$NON-NLS-1$ //$NON-NLS-2$
    }
    private static boolean same(Expression expression, IVariableBinding variable) {
        return expression instanceof SimpleName && variable.isEqualTo(JavaValueSourceSummary.variable(expression));
    }
    private static String text(String source, ASTNode node) { return source.substring(node.getStartPosition(), node.getStartPosition() + node.getLength()); }
    private static boolean overlap(int a, int n, int b, int m) { return a < b + m && b < a + n; }
    private static void require(boolean valid) { if (!valid) throw unavailable(); }
    private static IllegalArgumentException unavailable() { return new IllegalArgumentException("ORDERED_POWER_SOURCE_REPLAY"); } //$NON-NLS-1$
}
