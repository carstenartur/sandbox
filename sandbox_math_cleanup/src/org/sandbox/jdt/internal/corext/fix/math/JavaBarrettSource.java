/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import de.regelsuche.ast.Expr;
import de.regelsuche.math.algorithms.modular.BarrettReduction;
import de.regelsuche.sdk.optimization.OptimizationBudget;
import de.regelsuche.sdk.optimization.modular.BarrettReductionSdk;
import de.regelsuche.search.program.ComputationBackend;
import java.math.BigInteger;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import org.eclipse.jdt.core.dom.*;

/** Proves the complete Java kernel before the shared theorem may project a remainder. */
final class JavaBarrettSource {
    private static final long PROOF_WORK = 2_000;
    private static final String BIG_INTEGER = "java.math.BigInteger"; //$NON-NLS-1$
    private JavaBarrettSource() { }

    record Kernel(BarrettReduction.Parameters parameters, List<IVariableBinding> constants) {
        Kernel { constants = List.copyOf(constants); }
        boolean proves(CompilationUnit unit, Expr argument, Map<String, ComputationBackend.Type> inputs) {
            // Reserve the entire bounded proof, including unsuccessful attempts, in the
            // existing request-local account. No independent per-call search allowance.
            if (!JavaSourceContext.chargeSourceWork(unit, PROOF_WORK)) return false;
            var budget = new OptimizationBudget(PROOF_WORK, 512, 8, 1_000);
            return BarrettReductionSdk.project(parameters, argument, inputs, budget,
                    () -> !JavaSourceContext.chargeSourceWork(unit, 0)).verified().isPresent();
        }
    }

    static Kernel resolve(CompilationUnit unit, MethodInvocation call) {
        IMethodBinding invoked = call.resolveMethodBinding();
        if (!eligible(invoked) || call.arguments().size() != 1 || !sameCaller(call, invoked)
                || call.getExpression() != null && (!(call.getExpression() instanceof Name name)
                    || !(name.resolveBinding() instanceof ITypeBinding))) return null;
        if (!(unit.findDeclaringNode(invoked.getMethodDeclaration()) instanceof MethodDeclaration declaration)
                || declaration.getBody() == null || !eligible(declaration.resolveBinding())
                || !same(invoked.getMethodDeclaration(), declaration.resolveBinding().getMethodDeclaration())
                || declaration.parameters().size() != 1 || declaration.getLength() > 8_192) return null;
        List<?> statements = declaration.getBody().statements();
        if (statements.size() != 5 || !JavaSourceContext.chargeSourceWork(unit, declaration.getLength())) return null;
        IVariableBinding input = ((SingleVariableDeclaration) declaration.parameters().getFirst()).resolveBinding();
        VariableDeclarationFragment quotient = local(statements.get(0)), remainder = local(statements.get(1));
        if (!valid(input) || quotient == null || remainder == null
                || !(unwrap(quotient.getInitializer()) instanceof MethodInvocation shifted)
                || !operation(shifted, "shiftRight", "int") //$NON-NLS-1$ //$NON-NLS-2$
                || !(unwrap(shifted.getExpression()) instanceof MethodInvocation multiplied)
                || !operation(multiplied, "multiply", BIG_INTEGER) || !variable(multiplied.getExpression(), input)) return null; //$NON-NLS-1$
        Object shiftValue = JavaConstantSource.value(unit, (Expression) shifted.arguments().getFirst());
        BigInteger reciprocal = constant(unit, (Expression) multiplied.arguments().getFirst());
        if (!(shiftValue instanceof Integer shift) || reciprocal == null
                || !(unwrap(remainder.getInitializer()) instanceof MethodInvocation difference)
                || !operation(difference, "subtract", BIG_INTEGER) || !variable(difference.getExpression(), input) //$NON-NLS-1$
                || !(unwrap((Expression) difference.arguments().getFirst()) instanceof MethodInvocation product)
                || !operation(product, "multiply", BIG_INTEGER) || !variable(product.getExpression(), quotient.resolveBinding())) return null; //$NON-NLS-1$
        BigInteger modulus = constant(unit, (Expression) product.arguments().getFirst());
        if (modulus == null || !correction(unit, statements.get(2), remainder.resolveBinding(), modulus)
                || !correction(unit, statements.get(3), remainder.resolveBinding(), modulus)
                || !(statements.get(4) instanceof ReturnStatement returned)
                || !variable(returned.getExpression(), remainder.resolveBinding())) return null;
        var constants = new LinkedHashSet<IVariableBinding>();
        declaration.getBody().accept(new ASTVisitor() {
            @Override public boolean visit(SimpleName name) {
                if (name.resolveBinding() instanceof IVariableBinding binding && binding.isField()
                        && type(binding.getType(), BIG_INTEGER) && !type(binding.getDeclaringClass(), BIG_INTEGER))
                    constants.add(binding.getVariableDeclaration());
                return true;
            }
        });
        try { return new Kernel(new BarrettReduction.Parameters(modulus, shift, reciprocal, 2), List.copyOf(constants)); }
        catch (IllegalArgumentException unsupported) { return null; }
    }

    private static boolean eligible(IMethodBinding method) {
        if (!valid(method) || method.isConstructor() || method.isVarargs() || method.isGenericMethod()
                || method.isParameterizedMethod() || method.getExceptionTypes().length != 0
                || !type(method.getReturnType(), BIG_INTEGER) || method.getParameterTypes().length != 1
                || !type(method.getParameterTypes()[0], BIG_INTEGER)) return false;
        int flags = method.getModifiers();
        return Modifier.isPrivate(flags) && Modifier.isStatic(flags) && !Modifier.isSynchronized(flags)
                && !Modifier.isNative(flags) && !Modifier.isAbstract(flags);
    }

    private static boolean sameCaller(ASTNode call, IMethodBinding binding) {
        for (ASTNode node = call.getParent(); node != null; node = node.getParent())
            if (node instanceof MethodDeclaration method)
                return valid(method.resolveBinding()) && same(method.resolveBinding().getDeclaringClass(), binding.getDeclaringClass());
        return false;
    }

    private static VariableDeclarationFragment local(Object statement) {
        if (!(statement instanceof VariableDeclarationStatement declaration) || declaration.fragments().size() != 1
                || !(declaration.fragments().getFirst() instanceof VariableDeclarationFragment fragment)
                || !valid(fragment.resolveBinding()) || fragment.resolveBinding().isField()
                || !type(fragment.resolveBinding().getType(), BIG_INTEGER) || fragment.getInitializer() == null) return null;
        return fragment;
    }

    private static boolean correction(CompilationUnit unit, Object statement, IVariableBinding remainder, BigInteger modulus) {
        if (!(statement instanceof IfStatement branch) || branch.getElseStatement() != null
                || !(unwrap(branch.getExpression()) instanceof InfixExpression comparison)
                || comparison.getOperator() != InfixExpression.Operator.GREATER_EQUALS || !comparison.extendedOperands().isEmpty()
                || !Integer.valueOf(0).equals(JavaConstantSource.value(unit, comparison.getRightOperand()))
                || !(unwrap(comparison.getLeftOperand()) instanceof MethodInvocation compare)
                || !operation(compare, "compareTo", BIG_INTEGER) || !variable(compare.getExpression(), remainder) //$NON-NLS-1$
                || !modulus.equals(constant(unit, (Expression) compare.arguments().getFirst()))) return false;
        Statement action = branch.getThenStatement();
        if (action instanceof Block block && block.statements().size() == 1) action = (Statement) block.statements().getFirst();
        return action instanceof ExpressionStatement expression && expression.getExpression() instanceof Assignment assignment
                && assignment.getOperator() == Assignment.Operator.ASSIGN && variable(assignment.getLeftHandSide(), remainder)
                && unwrap(assignment.getRightHandSide()) instanceof MethodInvocation subtraction
                && operation(subtraction, "subtract", BIG_INTEGER) && variable(subtraction.getExpression(), remainder) //$NON-NLS-1$
                && modulus.equals(constant(unit, (Expression) subtraction.arguments().getFirst()));
    }

    private static boolean operation(MethodInvocation call, String name, String parameter) {
        IMethodBinding method = call.resolveMethodBinding();
        return valid(method) && !Modifier.isStatic(method.getModifiers()) && method.getName().equals(name)
                && type(method.getMethodDeclaration().getDeclaringClass(), BIG_INTEGER)
                && method.getParameterTypes().length == 1 && type(method.getParameterTypes()[0], parameter)
                && call.arguments().size() == 1 && call.getExpression() != null;
    }

    private static BigInteger constant(CompilationUnit unit, Expression expression) {
        expression = unwrap(expression);
        if (expression instanceof Name name && name.resolveBinding() instanceof IVariableBinding binding) {
            if (name instanceof QualifiedName qualified && !(qualified.getQualifier().resolveBinding() instanceof ITypeBinding)) return null;
            if (valid(binding) && binding.isField() && type(binding.getDeclaringClass(), BIG_INTEGER)) {
                return switch (binding.getName()) {
                    case "ZERO" -> BigInteger.ZERO; //$NON-NLS-1$
                    case "ONE" -> BigInteger.ONE; //$NON-NLS-1$
                    case "TWO" -> BigInteger.TWO; //$NON-NLS-1$
                    case "TEN" -> BigInteger.TEN; //$NON-NLS-1$
                    default -> null;
                };
            }
            if (!valid(binding) || !binding.isField() || !Modifier.isStatic(binding.getModifiers())
                    || !Modifier.isFinal(binding.getModifiers()) || !sameCallerField(expression, binding)) return null;
            var fact = JavaSourceContext.constant(unit, binding);
            return fact == null ? null : fact.value();
        }
        if (expression instanceof ClassInstanceCreation creation && creation.getAnonymousClassDeclaration() == null
                && type(creation.resolveTypeBinding(), BIG_INTEGER) && creation.arguments().size() == 1
                && creation.arguments().getFirst() instanceof StringLiteral literal && literal.getLiteralValue().length() <= 2_048) {
            try { return new BigInteger(literal.getLiteralValue()); }
            catch (NumberFormatException unsupported) { return null; }
        }
        if (expression instanceof MethodInvocation call && valid(call.resolveMethodBinding())
                && Modifier.isStatic(call.resolveMethodBinding().getModifiers())
                && type(call.resolveMethodBinding().getDeclaringClass(), BIG_INTEGER)
                && call.resolveMethodBinding().getName().equals("valueOf") && call.arguments().size() == 1 //$NON-NLS-1$
                && (call.getExpression() == null || call.getExpression() instanceof Name name && name.resolveBinding() instanceof ITypeBinding)
                && JavaConstantSource.value(unit, (Expression) call.arguments().getFirst()) instanceof Number value)
            return BigInteger.valueOf(value.longValue());
        return null;
    }

    private static boolean variable(Expression expression, IVariableBinding expected) {
        return unwrap(expression) instanceof SimpleName name && same(name.resolveBinding(), expected);
    }
    private static boolean sameCallerField(ASTNode expression, IVariableBinding field) {
        for (ASTNode node = expression.getParent(); node != null; node = node.getParent())
            if (node instanceof MethodDeclaration method)
                return valid(method.resolveBinding()) && same(method.resolveBinding().getDeclaringClass(), field.getDeclaringClass());
        return false;
    }
    private static Expression unwrap(Expression expression) {
        while (expression instanceof ParenthesizedExpression parenthesized) expression = parenthesized.getExpression();
        return expression;
    }
    private static boolean type(ITypeBinding type, String name) { return valid(type) && type.getQualifiedName().equals(name); }
    private static boolean valid(IBinding binding) { return binding != null && !binding.isRecovered() && binding.getKey() != null; }
    private static boolean same(IBinding left, IBinding right) { return valid(left) && valid(right) && left.getKey().equals(right.getKey()); }
}
