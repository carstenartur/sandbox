/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaByteFieldContract.*;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jdt.core.dom.*;
import de.regelsuche.math.algorithms.iteration.BinaryFieldArithmetic;
import de.regelsuche.math.algorithms.iteration.IterationLimits;
import de.regelsuche.math.algorithms.power.FixedPowerPlan;
import de.regelsuche.sdk.optimization.*;
import de.regelsuche.sdk.optimization.iteration.BinaryFieldSdk;

/** Fixed byte-field inverse chains, with source-bound multiplication and table-free square replay. */
final class JavaByteFieldPowerOptimizer {
    private static final String SCHEMA = "source-binary-field-power/1"; //$NON-NLS-1$
    private static final String DESCRIPTION = "Checked byte-field inverse: seven linear squares and four products; zero preserved; no measured runtime claim"; //$NON-NLS-1$
    private JavaByteFieldPowerOptimizer() { }

    static void optimize(CompilationUnit ast, String source, MathCleanUpOptions options, IProgressMonitor monitor,
            int selected, int selectedLength, Map<String, String> compiler, MathematicalAnalysis.SourceEnvironment environment,
            List<MathematicalAnalysis.Replacement> edits, List<MathematicalAnalysis.VerifiedRegion> evidence,
            List<MathematicalAnalysis.Diagnostic> diagnostics, JavaValueSourceSummary.Work work) {
        if (!options.mathematicalOptIn() || !options.kinds().contains(NumericKind.BYTE) || !options.kinds().contains(NumericKind.INT)
                || options.goal() != OptimizationGoal.LOWER_ESTIMATED_RUNTIME) return;
        JavaSourceContext.valueWork(ast, work);
        try {
            for (Object item : ast.types()) {
                work.charge(1);
                if (!(item instanceof TypeDeclaration owner) || owner.isInterface()) continue;
                int start = owner.getStartPosition(), length = owner.getLength();
                if (edits.stream().anyMatch(edit -> overlap(start, length, edit.offset(), edit.length()))) continue;
                for (MethodDeclaration method : owner.getMethods()) {
                    work.charge(1);
                    if (selected >= 0 && !overlap(method.getStartPosition(), method.getLength(), selected, Math.max(1, selectedLength))) continue;
                    var contract = new JavaByteFieldContract().resolvePower(ast, method, work);
                    if (contract == null) continue;
                    var fields = fields(contract.moduli(), options, work);
                    String original = text(source, owner);
                    var names = new HashSet<String>();
                    owner.accept(new ASTVisitor() {
                        @Override public boolean visit(SimpleName name) { work.charge(1); names.add(name.getIdentifier()); return true; }
                    });
                    String helper = "mathByteSquare"; //$NON-NLS-1$
                    while (!names.add(helper)) { work.charge(1); helper += "_"; } //$NON-NLS-1$
                    String prefix = "mathByte"; //$NON-NLS-1$
                    while (hasPrefix(names, prefix)) { work.charge(names.size()); prefix += "_"; } //$NON-NLS-1$
                    String rewritten = emit(source, contract, fields, helper, prefix);
                    String generated = source.substring(0, start) + rewritten + source.substring(start + length);
                    work.charge(generated.length());
                    var after = MathematicalAnalysis.checkGeneratedSource(ast, source, generated, compiler,
                        options.targetJava(), monitor, environment, start, length, rewritten.length());
                    String beforeHash = JavaComputationTask.hash(original), afterHash = JavaComputationTask.hash(rewritten);
                    var empty = new SourceEvaluationTrace(List.of());
                    long prior = work.used;
                    replay(ast, source, after, generated, start, start, original, rewritten, options, work);
                    var proof = new VerificationEvidence(SCHEMA, ComputationOptimizer.SEMANTICS_REVISION,
                        "binary-polynomial-and-exponent-replay/1", "masked-source-byte-power/1", beforeHash, afterHash, beforeHash, //$NON-NLS-1$ //$NON-NLS-2$
                        JavaComputationTask.hash(contract.moduli().toString()), options.safety(), CheckedPolicy.NONE,
                        new RuntimeObligations(RuntimeObligations.GuardKind.NONE, empty, empty, false, false, false, 0, 0),
                        List.of("IRREDUCIBLE_POLYNOMIAL", "EXHAUSTIVE_SQUARE_MAP", "FIXED_EXPONENT_254", "CLOSED_PURE_SOURCE_DISPATCH"), work.used - prior); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                    var plan = new JavaSourceRewritePlan("Source.java", JavaComputationTask.hash(source), source.length(), start, length, //$NON-NLS-1$
                        List.of(), List.of(), Map.of(), List.of(new JavaSourceRewritePlan.Change(start, length, beforeHash, rewritten)));
                    edits.add(new MathematicalAnalysis.Replacement(start, length, rewritten, DESCRIPTION));
                    evidence.add(new MathematicalAnalysis.VerifiedRegion(start, length, proof, null, original, rewritten, null, plan));
                    break;
                }
            }
        } catch (JavaValueSourceSummary.DeadlineExceeded expired) { throw expired; }
        catch (IllegalArgumentException unavailable) {
            diagnostics.add(new MathematicalAnalysis.Diagnostic("BINARY_FIELD_POWER_UNAVAILABLE", unavailable.getMessage(), //$NON-NLS-1$
                0, source.length(), MathematicalAnalysis.Stage.SOURCE));
        } finally { JavaSourceContext.valueWork(ast, null); }
    }

    static boolean isRegion(MathematicalAnalysis.VerifiedRegion region) {
        return region.proof() != null && SCHEMA.equals(region.proof().schemaRevision());
    }

    static void verifyCombined(CompilationUnit before, String originalSource, CompilationUnit after, String generated,
            MathematicalAnalysis.VerifiedRegion region, List<MathematicalAnalysis.Replacement> edits,
            MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        int shifted = region.offset();
        for (var edit : edits) {
            work.charge(1);
            if (edit.offset() < region.offset()) shifted += edit.replacement().length() - edit.length();
        }
        replay(before, originalSource, after, generated, region.offset(), shifted, region.original(), region.replacement(), options, work);
    }

    private static Map<Integer, BinaryFieldArithmetic.Verified> fields(List<Integer> moduli, MathCleanUpOptions options,
            JavaValueSourceSummary.Work work) {
        var result = new LinkedHashMap<Integer, BinaryFieldArithmetic.Verified>();
        for (int modulus : moduli) {
            var budget = work.allocate(Math.min(50_000, work.remaining()), options);
            var checked = BinaryFieldSdk.prepare(modulus, new IterationLimits(budget.maximumWork(), 32, budget.timeoutMillis()),
                () -> work.token().isCancelled());
            result.put(modulus, checked.verified().orElseThrow(() -> JavaValueSourceSummary.unavailable(checked.reason())));
        }
        return result;
    }

    private static String emit(String source, PowerContract contract, Map<Integer, BinaryFieldArithmetic.Verified> fields,
            String helper, String prefix) {
        String argument = ((SingleVariableDeclaration) contract.power().parameters().getFirst()).getName().getIdentifier();
        String exponent = ((SingleVariableDeclaration) contract.power().parameters().get(1)).getName().getIdentifier();
        var chain = fields.values().iterator().next().plan().inverse();
        StringBuilder body = new StringBuilder("{\nif ((" + exponent + " & 255) == 254) {\nint " + prefix + "1 = " + argument + " & 255;\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
        for (int i = 0; i < chain.multiplications().size(); i++) {
            var step = chain.multiplications().get(i);
            body.append("int ").append(prefix).append(i + 2).append(" = "); //$NON-NLS-1$ //$NON-NLS-2$
            if (step.left() == step.right()) body.append(helper).append('(').append(value(step.left(), prefix)).append(')');
            else body.append('(').append(contract.multiply().getName()).append('(').append(value(step.left(), prefix)).append(", ") //$NON-NLS-1$
                .append(value(step.right(), prefix)).append(") & 255)"); //$NON-NLS-1$
            body.append(";\n"); //$NON-NLS-1$
        }
        body.append("return (byte) ").append(value(chain.resultIndex(), prefix)).append(";\n}\n") //$NON-NLS-1$ //$NON-NLS-2$
            .append(text(source, contract.power().getBody())).append("\n}"); //$NON-NLS-1$
        String parameter = prefix + "Value"; //$NON-NLS-1$
        var square = new StringBuilder("\nprivate int " + helper + "(int " + parameter + ") {\n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        for (int i = 0; i < contract.moduli().size(); i++) {
            int modulus = contract.moduli().get(i);
            if (i + 1 < contract.moduli().size()) square.append("if (").append(contract.reduction().getName()).append(" == ").append(modulus).append(") "); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            square.append("return ").append(square(fields.get(modulus).plan().squareColumns(), parameter)).append(";\n"); //$NON-NLS-1$ //$NON-NLS-2$
        }
        square.append("}\n"); //$NON-NLS-1$
        String original = text(source, contract.owner());
        int bodyStart = contract.power().getBody().getStartPosition() - contract.owner().getStartPosition();
        String changed = original.substring(0, bodyStart) + body + original.substring(bodyStart + contract.power().getBody().getLength());
        return changed.substring(0, changed.length() - 1) + square + '}';
    }

    private static String square(List<Integer> columns, String name) {
        var terms = new ArrayList<String>();
        for (int bit = 0; bit < columns.size(); bit++) terms.add("(" + columns.get(bit) + " & -((" + name + " >>> " + bit + ") & 1))"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
        return String.join(" ^ ", terms); //$NON-NLS-1$
    }
    private static String value(int index, String prefix) { return index == 0 ? "1" : prefix + index; } //$NON-NLS-1$
    private static boolean hasPrefix(java.util.Set<String> names, String prefix) {
        for (String name : names) if (name.startsWith(prefix)) return true;
        return false;
    }

    private static void replay(CompilationUnit before, String originalSource, CompilationUnit after, String generated,
            int originalStart, int start, String original, String replacement, MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        require(originalSource.startsWith(original, originalStart) && generated.startsWith(replacement, start));
        ASTNode oldNode = NodeFinder.perform(before, originalStart, original.length());
        ASTNode newNode = NodeFinder.perform(after, start, replacement.length());
        require(oldNode instanceof TypeDeclaration && newNode instanceof TypeDeclaration);
        var oldOwner = (TypeDeclaration) oldNode; var owner = (TypeDeclaration) newNode;
        require(same(oldOwner.resolveBinding(), owner.resolveBinding()));
        for (var oldMethod : oldOwner.getMethods()) {
            var oldContract = new JavaByteFieldContract().resolvePower(before, oldMethod, work);
            if (oldContract == null) continue;
            MethodDeclaration method = null;
            for (var candidate : owner.getMethods()) if (same(candidate.resolveBinding(), oldMethod.resolveBinding())) method = candidate;
            if (method == null) throw JavaValueSourceSummary.unavailable("BINARY_FIELD_SOURCE_REPLAY"); //$NON-NLS-1$
            require(method.getBody() != null && method.getBody().statements().size() == 2);
            require(method.getBody().statements().getFirst() instanceof IfStatement && method.getBody().statements().get(1) instanceof Block);
            var branch = (IfStatement) method.getBody().statements().getFirst();
            var fallback = (Block) method.getBody().statements().get(1);
            require(branch.getElseStatement() == null && branch.getThenStatement() instanceof Block);
            var contract = new JavaByteFieldContract().resolvePower(after, method, fallback, work);
            if (contract == null) throw JavaValueSourceSummary.unavailable("BINARY_FIELD_SOURCE_REPLAY"); //$NON-NLS-1$
            require(contract.moduli().equals(oldContract.moduli()));
            require(text(originalSource, oldMethod.getBody()).equals(text(generated, fallback)));
            var condition = (IfStatement) pattern("if ((exponent & 255) == 254) {}").statements().getFirst(); //$NON-NLS-1$
            var match = new Match(work);
            require(match.bind("exponent", ((SingleVariableDeclaration) method.parameters().get(1)).resolveBinding()) //$NON-NLS-1$
                && branch.getExpression().subtreeMatch(match, condition.getExpression()));
            var steps = ((Block) branch.getThenStatement()).statements();
            require(steps.size() >= 3 && steps.size() <= 34);
            var values = new HashMap<String, Integer>();
            var seed = local(steps.getFirst());
            match = new Match(work);
            var seedPattern = (VariableDeclarationStatement) pattern("int value = base & 255;").statements().getFirst(); //$NON-NLS-1$
            require(match.bind("base", ((SingleVariableDeclaration) method.parameters().getFirst()).resolveBinding()) //$NON-NLS-1$
                && seed.getInitializer().subtreeMatch(match, ((VariableDeclarationFragment) seedPattern.fragments().getFirst()).getInitializer()));
            values.put(seed.resolveBinding().getKey(), 1);
            var operations = new ArrayList<FixedPowerPlan.Multiplication>();
            IMethodBinding square = null;
            for (int index = 1; index < steps.size() - 1; index++) {
                work.charge(1);
                var variable = local(steps.get(index));
                Expression initializer = unwrap(variable.getInitializer());
                if (initializer instanceof MethodInvocation call && call.arguments().size() == 1) {
                    require(call.getExpression() == null && valid(call.resolveMethodBinding()));
                    if (square == null) square = call.resolveMethodBinding();
                    require(same(square, call.resolveMethodBinding()));
                    int operand = reference(call.arguments().getFirst(), values);
                    operations.add(new FixedPowerPlan.Multiplication(operand, operand));
                } else {
                    require(initializer instanceof InfixExpression);
                    var mask = (InfixExpression) initializer;
                    require(mask.getOperator() == InfixExpression.Operator.AND && !mask.hasExtendedOperands() && constant(mask.getRightOperand(), 255)
                        && unwrap(mask.getLeftOperand()) instanceof MethodInvocation);
                    var call = (MethodInvocation) unwrap(mask.getLeftOperand());
                    require(call.getExpression() == null && call.arguments().size() == 2 && same(call.resolveMethodBinding(), contract.multiply().resolveBinding()));
                    operations.add(new FixedPowerPlan.Multiplication(reference(call.arguments().get(0), values), reference(call.arguments().get(1), values)));
                }
                require(values.put(variable.resolveBinding().getKey(), index + 1) == null);
            }
            require(steps.getLast() instanceof ReturnStatement && ((ReturnStatement) steps.getLast()).getExpression() instanceof CastExpression);
            var returned = (CastExpression) ((ReturnStatement) steps.getLast()).getExpression();
            require(primitive(returned.getType().resolveBinding(), "byte")); //$NON-NLS-1$
            var chain = new FixedPowerPlan(BigInteger.valueOf(254), operations, reference(returned.getExpression(), values));
            if (square == null) throw JavaValueSourceSummary.unavailable("BINARY_FIELD_SOURCE_REPLAY"); //$NON-NLS-1$
            require(same(square.getDeclaringClass(), owner.resolveBinding()) && Modifier.isPrivate(square.getModifiers())
                && !Modifier.isStatic(square.getModifiers()) && !Modifier.isSynchronized(square.getModifiers())
                && primitive(square.getReturnType(), "int") && square.getParameterTypes().length == 1 //$NON-NLS-1$
                && primitive(square.getParameterTypes()[0], "int")); //$NON-NLS-1$
            require(after.findDeclaringNode(square.getKey()) instanceof MethodDeclaration);
            var helper = (MethodDeclaration) after.findDeclaringNode(square.getKey());
            var checked = fields(contract.moduli(), options, work);
            checkSquare(helper, contract, checked, chain, options, work);
            // Reconstruct the complete original envelope: no other field, method or caller may have changed.
            String changedBody = text(generated, method.getBody());
            int bodyOffset = oldMethod.getBody().getStartPosition() - originalStart;
            String expected = original.substring(0, bodyOffset) + changedBody + original.substring(bodyOffset + oldMethod.getBody().getLength());
            expected = expected.substring(0, expected.length() - 1) + "\n" + text(generated, helper) + "\n}"; //$NON-NLS-1$ //$NON-NLS-2$
            require(expected.equals(replacement));
            return;
        }
        throw JavaValueSourceSummary.unavailable("BINARY_FIELD_SOURCE_REPLAY"); //$NON-NLS-1$
    }

    private static void checkSquare(MethodDeclaration helper, PowerContract contract,
            Map<Integer, BinaryFieldArithmetic.Verified> fields, FixedPowerPlan chain, MathCleanUpOptions options,
            JavaValueSourceSummary.Work work) {
        require(helper.getBody() != null && helper.parameters().size() == 1 && helper.getBody().statements().size() == fields.size());
        for (int index = 0; index < contract.moduli().size(); index++) {
            int modulus = contract.moduli().get(index);
            Statement statement = (Statement) helper.getBody().statements().get(index);
            if (index + 1 < fields.size()) {
                require(statement instanceof IfStatement);
                var conditional = (IfStatement) statement;
                var match = new Match(work);
                require(match.bind("reduction", contract.reduction()) && conditional.getElseStatement() == null //$NON-NLS-1$
                    && conditional.getExpression().subtreeMatch(match, ((IfStatement) pattern("if (reduction == " + modulus + ") {}").statements().getFirst()).getExpression())); //$NON-NLS-1$ //$NON-NLS-2$
                statement = conditional.getThenStatement();
            }
            require(statement instanceof ReturnStatement);
            var match = new Match(work);
            require(match.bind("value", ((SingleVariableDeclaration) helper.parameters().getFirst()).resolveBinding()) //$NON-NLS-1$
                && statement.subtreeMatch(match, pattern("return " + square(fields.get(modulus).plan().squareColumns(), "value") + ";").statements().getFirst())); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            var budget = work.allocate(Math.min(50_000, work.remaining()), options);
            var plan = new BinaryFieldArithmetic.Plan(modulus, fields.get(modulus).plan().squareColumns(), chain);
            require(BinaryFieldSdk.verify(modulus, plan, new IterationLimits(budget.maximumWork(), 32, budget.timeoutMillis()),
                () -> work.token().isCancelled()).verified().isPresent());
        }
    }

    private static VariableDeclarationFragment local(Object statement) {
        require(statement instanceof VariableDeclarationStatement);
        var declaration = (VariableDeclarationStatement) statement;
        require(declaration.fragments().size() == 1 && declaration.modifiers().isEmpty()
            && primitive(declaration.getType().resolveBinding(), "int")); //$NON-NLS-1$
        var variable = (VariableDeclarationFragment) declaration.fragments().getFirst();
        require(valid(variable.resolveBinding()) && variable.getInitializer() != null);
        return variable;
    }
    private static int reference(Object expression, Map<String, Integer> values) {
        if (expression instanceof Expression value && constant(value, 1)) return 0;
        require(expression instanceof SimpleName && ((SimpleName) expression).resolveBinding() instanceof IVariableBinding);
        Integer index = values.get(((SimpleName) expression).resolveBinding().getKey());
        require(index != null); return index;
    }
    private static Expression unwrap(Expression expression) {
        while (expression instanceof ParenthesizedExpression wrapped) expression = wrapped.getExpression();
        return expression;
    }
    private static boolean constant(Expression expression, int value) { return expression.resolveConstantExpressionValue() instanceof Integer number && number == value; }
    private static String text(String source, ASTNode node) { return source.substring(node.getStartPosition(), node.getStartPosition() + node.getLength()); }
    private static boolean overlap(int a, int size, int b, int other) { return a < b + other && b < a + size; }
    private static void require(boolean valid) { if (!valid) throw JavaValueSourceSummary.unavailable("BINARY_FIELD_SOURCE_REPLAY"); } //$NON-NLS-1$
}
