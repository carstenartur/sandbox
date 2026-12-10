/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaByteFieldContract.*;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.jdt.core.dom.*;
import de.regelsuche.math.algorithms.iteration.BinaryFieldArithmetic;

/** Read-back checker for the source realization of the core's eight byte-lane projection.
 * It decodes the arithmetic, independently of the loop/helper text emitter.
 */
final class JavaPackedByteKernel {
    private JavaPackedByteKernel() { }

    static IMethodBinding find(CompilationUnit request, JavaComputedByteField.Proof proof, JavaValueSourceSummary.Work work) {
        var owner = (TypeDeclaration) proof.kernel().getParent();
        if (!Modifier.isPublic(owner.getModifiers())) return null;
        for (MethodDeclaration candidate : owner.getMethods()) {
            work.charge(1);
            if (Modifier.isPublic(candidate.getModifiers()) && verify(request, candidate, proof.field(), work)) return candidate.resolveBinding();
        }
        return null;
    }

    static boolean verify(CompilationUnit request, MethodDeclaration method, BinaryFieldArithmetic.Verified field,
            JavaValueSourceSummary.Work work) {
        var binding = method.resolveBinding();
        if (!valid(binding) || !Modifier.isStatic(binding.getModifiers()) || Modifier.isSynchronized(binding.getModifiers())
                || Modifier.isNative(binding.getModifiers()) || binding.isVarargs() || binding.isGenericMethod()
                || binding.getExceptionTypes().length != 0 || !primitive(binding.getReturnType(), "long") //$NON-NLS-1$
                || binding.getParameterTypes().length != 2 || !primitive(binding.getParameterTypes()[0], "int") //$NON-NLS-1$
                || !primitive(binding.getParameterTypes()[1], "long") || method.getBody() == null) return false; //$NON-NLS-1$
        var scalar = ((SingleVariableDeclaration) method.parameters().get(0)).resolveBinding();
        var vector = ((SingleVariableDeclaration) method.parameters().get(1)).resolveBinding();
        List<?> statements = method.getBody().statements();
        if (statements.isEmpty() || !(statements.getLast() instanceof ReturnStatement returned)) return false;
        var stages = new ArrayList<IVariableBinding>();
        IVariableBinding selector = null;
        for (int i = 0; i < statements.size() - 1; i++) {
            work.charge(1);
            if (!(statements.get(i) instanceof VariableDeclarationStatement declaration)) return false;
            for (Object value : declaration.fragments()) {
                var fragment = (VariableDeclarationFragment) value;
                if (fragment.getInitializer() == null) return false;
                if (primitive(declaration.getType().resolveBinding(), "long") && selector == null && stages.isEmpty() //$NON-NLS-1$
                        && Long.valueOf(0x0101010101010101L).equals(fragment.getInitializer().resolveConstantExpressionValue())) {
                    selector = fragment.resolveBinding(); continue;
                }
                if (!primitive(declaration.getType().resolveBinding(), "int") || stages.size() >= 8) return false; //$NON-NLS-1$
                Expression initializer = strip(fragment.getInitializer());
                if (stages.isEmpty()) {
                    if (!(initializer instanceof InfixExpression mask) || mask.getOperator() != InfixExpression.Operator.AND
                            || mask.hasExtendedOperands() || !reference(mask.getLeftOperand(), scalar) || !integer(mask.getRightOperand(), 255)) return false;
                } else if (initializer instanceof MethodInvocation call) {
                    if (!JavaComputedByteField.staticReceiver(call) || call.arguments().size() != 1
                            || !reference((Expression) call.arguments().getFirst(), stages.getLast())
                            || !xtime(request, call.resolveMethodBinding(), field.plan().modulus(), work)) return false;
                } else if (!doubling(initializer, stages.getLast(), field.plan().modulus(), true)) return false;
                stages.add(fragment.resolveBinding());
            }
        }
        if (stages.size() != 8) return false;
        Expression result = strip(returned.getExpression());
        if (!(result instanceof InfixExpression xor) || xor.getOperator() != InfixExpression.Operator.XOR) return false;
        var terms = new ArrayList<Expression>();
        var pending = new java.util.ArrayDeque<Expression>(); pending.push(xor);
        while (!pending.isEmpty()) {
            work.charge(1); Expression node = strip(pending.pop());
            if (node instanceof InfixExpression part && part.getOperator() == InfixExpression.Operator.XOR) {
                for (int i = part.extendedOperands().size() - 1; i >= 0; i--) pending.push((Expression) part.extendedOperands().get(i));
                pending.push(part.getRightOperand()); pending.push(part.getLeftOperand());
            } else { terms.add(node); if (terms.size() > 8) return false; }
        }
        if (terms.size() != 8) return false;
        for (int bit = 0; bit < 8; bit++) {
            work.charge(1);
            if (!(strip(terms.get(bit)) instanceof InfixExpression product) || product.getOperator() != InfixExpression.Operator.TIMES
                    || product.hasExtendedOperands() || !reference(product.getRightOperand(), stages.get(bit))
                    || !(strip(product.getLeftOperand()) instanceof InfixExpression selection)
                    || selection.getOperator() != InfixExpression.Operator.AND || selection.hasExtendedOperands()) return false;
            Expression mask = strip(selection.getRightOperand());
            if (!(selector != null && reference(mask, selector)) && !Long.valueOf(0x0101010101010101L).equals(mask.resolveConstantExpressionValue())) return false;
            Expression projection = strip(selection.getLeftOperand());
            if (bit == 0 && reference(projection, vector)) continue;
            if (!(projection instanceof InfixExpression shift) || shift.getOperator() != InfixExpression.Operator.RIGHT_SHIFT_UNSIGNED
                    || shift.hasExtendedOperands() || !reference(shift.getLeftOperand(), vector) || !integer(shift.getRightOperand(), bit)) return false;
        }
        return true;
    }

    private static boolean xtime(CompilationUnit request, IMethodBinding binding, int modulus, JavaValueSourceSummary.Work work) {
        if (!valid(binding) || !Modifier.isStatic(binding.getModifiers()) || Modifier.isSynchronized(binding.getModifiers())
                || Modifier.isNative(binding.getModifiers()) || binding.isVarargs() || binding.isGenericMethod()
                || binding.getExceptionTypes().length != 0 || !primitive(binding.getReturnType(), "int") //$NON-NLS-1$
                || binding.getParameterTypes().length != 1 || !primitive(binding.getParameterTypes()[0], "int")) return false; //$NON-NLS-1$
        var definition = JavaSourceContext.definition(request, binding);
        if (definition == null || !(definition.declaration() instanceof MethodDeclaration method) || !JavaComputedByteField.inert(method, work)
                || method.getBody().statements().size() != 1 || !(method.getBody().statements().getFirst() instanceof ReturnStatement returned)) return false;
        return doubling(strip(returned.getExpression()), ((SingleVariableDeclaration) method.parameters().getFirst()).resolveBinding(), modulus, false);
    }

    private static boolean doubling(Expression expression, IVariableBinding previous, int modulus, boolean masked) {
        if (masked) {
            if (!(expression instanceof InfixExpression mask) || mask.getOperator() != InfixExpression.Operator.AND
                    || mask.hasExtendedOperands() || !integer(mask.getRightOperand(), 255)) return false;
            expression = strip(mask.getLeftOperand());
        }
        if (!(expression instanceof InfixExpression xor) || xor.getOperator() != InfixExpression.Operator.XOR || xor.hasExtendedOperands()
                || !(strip(xor.getLeftOperand()) instanceof InfixExpression left) || left.getOperator() != InfixExpression.Operator.LEFT_SHIFT
                || left.hasExtendedOperands() || !reference(left.getLeftOperand(), previous) || !integer(left.getRightOperand(), 1)
                || !(strip(xor.getRightOperand()) instanceof InfixExpression and) || and.getOperator() != InfixExpression.Operator.AND || and.hasExtendedOperands()) return false;
        Expression negated = integer(and.getLeftOperand(), modulus) ? strip(and.getRightOperand())
            : integer(and.getRightOperand(), modulus) ? strip(and.getLeftOperand()) : null;
        if (!(negated instanceof PrefixExpression minus) || minus.getOperator() != PrefixExpression.Operator.MINUS
                || !(strip(minus.getOperand()) instanceof InfixExpression high) || high.getOperator() != InfixExpression.Operator.RIGHT_SHIFT_UNSIGNED
                || high.hasExtendedOperands() || !reference(high.getLeftOperand(), previous) || !integer(high.getRightOperand(), 7)) return false;
        // The core proves every reduced double stays in 0..255, so its mask is redundant.
        return true;
    }
    private static Expression strip(Expression expression) { while (expression instanceof ParenthesizedExpression wrapped) expression = wrapped.getExpression(); return expression; }
    private static boolean reference(Expression expression, IVariableBinding binding) { return strip(expression) instanceof SimpleName name && same(name.resolveBinding(), binding); }
    private static boolean integer(Expression expression, int value) { return Integer.valueOf(value).equals(expression.resolveConstantExpressionValue()); }
}
