/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.math.BigInteger;
import java.util.List;
import org.eclipse.jdt.core.dom.*;
import de.regelsuche.math.algorithms.modular.BarrettReduction;

/** Closed Java bindings/CFG for a Barrett kernel. The SDK separately proves its actual argument's range and arithmetic. */
final class JavaBarrettSource {
    private JavaBarrettSource() { }
    record Kernel(MethodDeclaration declaration, BarrettReduction.Parameters parameters) { }

    static boolean possible(IMethodBinding binding) {
        return binding != null && Modifier.isStatic(binding.getModifiers()) && JavaValueSourceSummary.big(binding.getReturnType())
            && binding.getParameterTypes().length == 1 && JavaValueSourceSummary.big(binding.getParameterTypes()[0]);
    }

    static Kernel inspect(MethodDeclaration method, JavaValueSourceSummary.Session session, JavaValueSourceSummary.Work work) {
        work.charge(1);
        if (!possible(method.resolveBinding()) || method.getBody() == null || method.getBody().statements().size() != 5) return null;
        require(!Modifier.isNative(method.getModifiers()) && !Modifier.isSynchronized(method.getModifiers())
            && method.typeParameters().isEmpty() && method.parameters().size() == 1, "BARRETT_SOURCE_METHOD"); //$NON-NLS-1$
        var input = ((SingleVariableDeclaration) method.parameters().getFirst()).resolveBinding();
        require(input != null, "BARRETT_SOURCE_INPUT"); //$NON-NLS-1$
        List<?> statements = method.getBody().statements();
        var quotient = local(statements.get(0), work); var remainder = local(statements.get(1), work);
        // q = x.multiply(mu).shiftRight(2K), using the actual resolved JDK methods.
        var shift = call(quotient.getInitializer(), "shiftRight", work); //$NON-NLS-1$
        var scaled = call(shift.getExpression(), "multiply", work); //$NON-NLS-1$
        read(scaled.getExpression(), input, work);
        BigInteger mu = scalar((Expression) scaled.arguments().getFirst(), session, work);
        int width = constantInt((Expression) shift.arguments().getFirst(), method.resolveBinding().getDeclaringClass(), work, 0);
        // r = x.subtract(q.multiply(p)). The same p binding must be used at both corrections.
        var subtract = call(remainder.getInitializer(), "subtract", work); //$NON-NLS-1$
        read(subtract.getExpression(), input, work);
        var product = call((Expression) subtract.arguments().getFirst(), "multiply", work); //$NON-NLS-1$
        read(product.getExpression(), quotient.resolveBinding(), work);
        var modulusExpression = (Expression) product.arguments().getFirst();
        var modulus = field(modulusExpression, work); BigInteger p = scalar(modulusExpression, session, work);
        correction(statements.get(2), remainder.resolveBinding(), modulus, work);
        correction(statements.get(3), remainder.resolveBinding(), modulus, work);
        require(statements.get(4) instanceof ReturnStatement, "BARRETT_SOURCE_RETURN"); //$NON-NLS-1$
        read(((ReturnStatement) statements.get(4)).getExpression(), remainder.resolveBinding(), work);
        return new Kernel(method, new BarrettReduction.Parameters(p, width, mu, 2));
    }

    private static void correction(Object statement, IVariableBinding remainder, IVariableBinding modulus,
            JavaValueSourceSummary.Work work) {
        work.charge(1); require(statement instanceof IfStatement, "BARRETT_SOURCE_CORRECTION"); //$NON-NLS-1$
        var branch = (IfStatement) statement;
        require(branch.getElseStatement() == null && unwrap(branch.getExpression(), work) instanceof InfixExpression,
            "BARRETT_SOURCE_CORRECTION"); //$NON-NLS-1$
        var condition = (InfixExpression) unwrap(branch.getExpression(), work);
        require(condition.getOperator() == InfixExpression.Operator.GREATER_EQUALS && !condition.hasExtendedOperands()
            && constantInt(condition.getRightOperand(), modulus.getDeclaringClass(), work, 0) == 0, "BARRETT_SOURCE_CORRECTION_GUARD"); //$NON-NLS-1$
        var compare = call(condition.getLeftOperand(), "compareTo", work); //$NON-NLS-1$
        read(compare.getExpression(), remainder, work);
        require(modulus.isEqualTo(field((Expression) compare.arguments().getFirst(), work)), "BARRETT_SOURCE_MODULUS_BINDING"); //$NON-NLS-1$
        Statement action = branch.getThenStatement();
        if (action instanceof Block block) {
            require(block.statements().size() == 1, "BARRETT_SOURCE_CORRECTION_BLOCK"); //$NON-NLS-1$
            action = (Statement) block.statements().getFirst();
        }
        require(action instanceof ExpressionStatement expression && expression.getExpression() instanceof Assignment,
            "BARRETT_SOURCE_CORRECTION_ASSIGNMENT"); //$NON-NLS-1$
        var assignment = (Assignment) ((ExpressionStatement) action).getExpression();
        require(assignment.getOperator() == Assignment.Operator.ASSIGN, "BARRETT_SOURCE_CORRECTION_ASSIGNMENT"); //$NON-NLS-1$
        read(assignment.getLeftHandSide(), remainder, work);
        var subtract = call(assignment.getRightHandSide(), "subtract", work); //$NON-NLS-1$
        read(subtract.getExpression(), remainder, work);
        require(modulus.isEqualTo(field((Expression) subtract.arguments().getFirst(), work)), "BARRETT_SOURCE_MODULUS_BINDING"); //$NON-NLS-1$
    }

    private static VariableDeclarationFragment local(Object statement, JavaValueSourceSummary.Work work) {
        work.charge(1); require(statement instanceof VariableDeclarationStatement, "BARRETT_SOURCE_LOCAL"); //$NON-NLS-1$
        var declaration = (VariableDeclarationStatement) statement;
        require(declaration.fragments().size() == 1 && JavaValueSourceSummary.big(declaration.getType().resolveBinding()),
            "BARRETT_SOURCE_LOCAL"); //$NON-NLS-1$
        var local = (VariableDeclarationFragment) declaration.fragments().getFirst();
        require(local.resolveBinding() != null && !local.resolveBinding().isField() && local.extraDimensions().isEmpty()
            && local.getInitializer() != null, "BARRETT_SOURCE_LOCAL"); //$NON-NLS-1$
        return local;
    }

    private static MethodInvocation call(Expression expression, String operation, JavaValueSourceSummary.Work work) {
        expression = unwrap(expression, work);
        require(expression instanceof MethodInvocation, "BARRETT_SOURCE_CALL"); //$NON-NLS-1$
        var call = (MethodInvocation) expression; var binding = call.resolveMethodBinding();
        if (binding == null) throw JavaValueSourceSummary.unavailable("BARRETT_SOURCE_JDK_BINDING"); //$NON-NLS-1$
        require(!binding.isRecovered() && !binding.getDeclaringClass().isFromSource()
            && JavaValueSourceSummary.big(binding.getDeclaringClass()) && !Modifier.isStatic(binding.getModifiers())
            && binding.getName().equals(operation) && binding.getParameterTypes().length == 1 && call.arguments().size() == 1,
            "BARRETT_SOURCE_JDK_BINDING"); //$NON-NLS-1$
        var parameter = binding.getParameterTypes()[0];
        require(operation.equals("shiftRight") ? parameter.isPrimitive() && parameter.getName().equals("int") //$NON-NLS-1$ //$NON-NLS-2$
            : JavaValueSourceSummary.big(parameter), "BARRETT_SOURCE_JDK_PARAMETER"); //$NON-NLS-1$
        require(operation.equals("compareTo") ? binding.getReturnType().isPrimitive() && binding.getReturnType().getName().equals("int") //$NON-NLS-1$ //$NON-NLS-2$
            : JavaValueSourceSummary.big(binding.getReturnType()), "BARRETT_SOURCE_JDK_RESULT"); //$NON-NLS-1$
        return call;
    }

    private static void read(Expression expression, IVariableBinding expected, JavaValueSourceSummary.Work work) {
        expression = unwrap(expression, work);
        require(expression instanceof SimpleName name && expected != null && expected.isEqualTo(name.resolveBinding()),
            "BARRETT_SOURCE_LOCAL_BINDING"); //$NON-NLS-1$
    }

    private static IVariableBinding field(Expression expression, JavaValueSourceSummary.Work work) {
        expression = unwrap(expression, work); var binding = JavaValueSourceSummary.variable(expression);
        require(expression instanceof Name name && binding != null && binding.isField() && Modifier.isStatic(binding.getModifiers())
            && Modifier.isFinal(binding.getModifiers()) && JavaValueSourceSummary.big(binding.getType())
            && JavaSourceTypeNames.directFieldRead(name, binding, work::charge), "BARRETT_SOURCE_CONSTANT_BINDING"); //$NON-NLS-1$
        return binding;
    }

    private static BigInteger scalar(Expression expression, JavaValueSourceSummary.Session session, JavaValueSourceSummary.Work work) {
        var field = field(expression, work);
        return JavaFixedPowerConstant.scalar(JavaValueSourceSummary.scalar(session.barrettConstant(field)), work);
    }

    private static int constantInt(Expression expression, ITypeBinding owner, JavaValueSourceSummary.Work work, int depth) {
        work.charge(1); require(depth < 32, "BARRETT_SOURCE_CONSTANT_DEPTH"); //$NON-NLS-1$
        if (expression instanceof ParenthesizedExpression parentheses) return constantInt(parentheses.getExpression(), owner, work, depth + 1);
        if (expression instanceof Name name && name.resolveBinding() instanceof IVariableBinding binding) {
            require(binding.isField() && Modifier.isStatic(binding.getModifiers()) && Modifier.isFinal(binding.getModifiers())
                && owner.isEqualTo(binding.getDeclaringClass()) && binding.getConstantValue() instanceof Integer
                && JavaSourceTypeNames.directFieldRead(name, binding, work::charge),
                "BARRETT_SOURCE_CONSTANT_INT"); //$NON-NLS-1$
        } else if (expression instanceof InfixExpression infix) {
            require(!infix.hasExtendedOperands(), "BARRETT_SOURCE_CONSTANT_INT"); //$NON-NLS-1$
            constantInt(infix.getLeftOperand(), owner, work, depth + 1); constantInt(infix.getRightOperand(), owner, work, depth + 1);
        } else if (expression instanceof PrefixExpression prefix) {
            require(prefix.getOperator() == PrefixExpression.Operator.PLUS || prefix.getOperator() == PrefixExpression.Operator.MINUS,
                "BARRETT_SOURCE_CONSTANT_INT"); //$NON-NLS-1$
            constantInt(prefix.getOperand(), owner, work, depth + 1);
        } else require(expression instanceof NumberLiteral, "BARRETT_SOURCE_CONSTANT_INT"); //$NON-NLS-1$
        Object value = expression.resolveConstantExpressionValue();
        require(value instanceof Integer, "BARRETT_SOURCE_CONSTANT_INT"); return (Integer) value; //$NON-NLS-1$
    }

    private static Expression unwrap(Expression expression, JavaValueSourceSummary.Work work) {
        work.charge(1); int depth = 0;
        while (expression instanceof ParenthesizedExpression parentheses) {
            work.charge(1); require(++depth < 32, "BARRETT_SOURCE_PARENS"); expression = parentheses.getExpression(); //$NON-NLS-1$
        }
        return expression;
    }
    private static void require(boolean valid, String reason) { if (!valid) throw JavaValueSourceSummary.unavailable(reason); }
}
