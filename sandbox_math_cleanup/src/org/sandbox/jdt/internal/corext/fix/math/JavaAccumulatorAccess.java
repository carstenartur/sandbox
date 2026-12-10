/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.eclipse.jdt.core.dom.*;
import de.regelsuche.math.algorithms.certificates.CertificateWork;

/** Closed source facts for total guards and primitive finalizers of an ordered accumulator. */
final class JavaAccumulatorAccess {
    final CertificateWork work;
    private final Map<String, MethodDeclaration> methods = new HashMap<>();
    private final Map<String, TypeDeclaration> types = new HashMap<>();
    private final Set<String> checking = new HashSet<>();
    private final Set<String> inertOwners = new HashSet<>();

    JavaAccumulatorAccess(CertificateWork work) { this.work = work; }
    void inspect(CompilationUnit ast) {
        ast.accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(TypeDeclaration node) {
                require(node.resolveBinding() != null);
                types.put(node.resolveBinding().getTypeDeclaration().getKey(), node); return true;
            }
            @Override public boolean visit(MethodDeclaration node) {
                require(node.resolveBinding() != null);
                methods.put(node.resolveBinding().getMethodDeclaration().getKey(), node); return true;
            }
        });
    }

    /** Effect-free guard reads; a private nullable array may raise NPE, caught only in the emitted preflight. */
    String guard(Expression expression) {
        work.charge(1);
        Expression e = unwrapped(expression);
        if (safeConstant(e, work, 0) || e instanceof ThisExpression) return "true"; //$NON-NLS-1$
        if (e instanceof SimpleName name) {
            require(name.resolveBinding() instanceof IVariableBinding);
            var binding = (IVariableBinding) name.resolveBinding();
            require(!Modifier.isVolatile(binding.getModifiers()));
            require(!binding.isField() || !Modifier.isStatic(binding.getModifiers()));
            return "true"; //$NON-NLS-1$
        }
        if (e instanceof QualifiedName name) {
            if (name.getName().getIdentifier().equals("length") && name.getQualifier().resolveTypeBinding().isArray()) //$NON-NLS-1$
                return nonnull(name.getQualifier());
            require(name.resolveBinding() instanceof IVariableBinding);
            var field = (IVariableBinding) name.resolveBinding();
            require(!Modifier.isStatic(field.getModifiers()) && !Modifier.isVolatile(field.getModifiers()));
            return nonnull(name.getQualifier());
        }
        if (e instanceof FieldAccess field) {
            var binding = field.resolveFieldBinding(); if (binding == null) throw unavailable();
            require(!Modifier.isStatic(binding.getModifiers()) && !Modifier.isVolatile(binding.getModifiers()));
            return nonnull(field.getExpression());
        }
        if (e instanceof ArrayAccess access) {
            primitive(access.getIndex());
            return nonnull(access.getArray()) + " && (" + access.getIndex() + ") >= 0 && (" + access.getIndex() //$NON-NLS-1$ //$NON-NLS-2$
                + ") < (" + access.getArray() + ").length"; //$NON-NLS-1$ //$NON-NLS-2$
        }
        if (e instanceof MethodInvocation call) return getterGuard(call);
        throw unavailable();
    }

    String nonnull(Expression expression) {
        return "(" + guard(expression) + ") && (" + expression + ") != null"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
    }

    private String getterGuard(MethodInvocation call) {
        IMethodBinding binding = call.resolveMethodBinding();
        if (binding == null || Modifier.isStatic(binding.getModifiers())) throw unavailable();
        var method = method(binding);
        require(!Modifier.isSynchronized(binding.getModifiers()) && method.getBody().statements().size() == 1
            && method.getBody().statements().getFirst() instanceof ReturnStatement);
        Expression returned = unwrapped(((ReturnStatement) method.getBody().statements().getFirst()).getExpression());
        Expression receiver = call.getExpression();
        String text = receiver == null ? "this" : receiver.toString(); //$NON-NLS-1$
        String guard = (receiver == null ? "true" : nonnull(receiver)) + " && (" + text + ").getClass() == " //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            + binding.getDeclaringClass().getErasure().getQualifiedName() + ".class"; //$NON-NLS-1$
        if (returned instanceof ArrayAccess indexed) {
            var field = instanceField(indexed.getArray());
            require(indexed.getIndex() instanceof SimpleName && call.arguments().size() == 1 && method.parameters().size() == 1);
            var parameter = ((SingleVariableDeclaration) method.parameters().getFirst()).resolveBinding();
            require(parameter != null && same(((SimpleName) indexed.getIndex()).resolveBinding(), parameter));
            String length = lengthGetter(binding.getDeclaringClass(), field);
            Expression index = (Expression) call.arguments().getFirst(); primitive(index);
            return guard + " && (" + index + ") >= 0 && (" + index + ") < (" + text + ")." + length + "()"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
        }
        require(call.arguments().isEmpty() && method.parameters().isEmpty());
        instanceField(returned);
        return guard;
    }

    private String lengthGetter(ITypeBinding type, IVariableBinding field) {
        var declaration = types.get(type.getTypeDeclaration().getKey()); if (declaration == null) throw unavailable();
        for (var method : declaration.getMethods()) {
            work.charge(1);
            if (method.parameters().isEmpty() && method.getBody() != null && method.getBody().statements().size() == 1
                    && !Modifier.isPrivate(method.getModifiers()) && !Modifier.isStatic(method.getModifiers())
                    && !Modifier.isSynchronized(method.getModifiers())
                    && method.getBody().statements().getFirst() instanceof ReturnStatement result
                    && result.getExpression() instanceof QualifiedName length && length.getName().getIdentifier().equals("length") //$NON-NLS-1$
                    && same(length.getQualifier().resolveBinding(), field)) return method.getName().getIdentifier();
        }
        throw unavailable();
    }

    private static IVariableBinding instanceField(Expression expression) {
        IVariableBinding field = variable(expression);
        if (field == null || !field.isField() || Modifier.isStatic(field.getModifiers()) || Modifier.isVolatile(field.getModifiers())) throw unavailable();
        require(expression instanceof SimpleName || expression instanceof FieldAccess access && access.getExpression() instanceof ThisExpression);
        return field;
    }

    void primitive(Expression expression) { scalar(expression, read -> { throw unavailable(); }); }

    void scalar(Expression expression, java.util.function.Consumer<ArrayAccess> reads) {
        work.charge(1);
        Expression e = unwrapped(expression);
        require(e.resolveTypeBinding() != null && e.resolveTypeBinding().isPrimitive()
            && !Set.of("float", "double", "void").contains(e.resolveTypeBinding().getName())); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        if (safeConstant(e, work, 0)) return;
        if (e instanceof SimpleName name) {
            require(name.resolveBinding() instanceof IVariableBinding binding && !binding.isField()); return;
        }
        if (e instanceof ArrayAccess access) { reads.accept(access); return; }
        if (e instanceof CastExpression cast) { scalar(cast.getExpression(), reads); return; }
        if (e instanceof PrefixExpression prefix) {
            require(prefix.getOperator() != PrefixExpression.Operator.INCREMENT && prefix.getOperator() != PrefixExpression.Operator.DECREMENT);
            scalar(prefix.getOperand(), reads); return;
        }
        if (e instanceof InfixExpression infix) {
            if (infix.getOperator() == InfixExpression.Operator.DIVIDE || infix.getOperator() == InfixExpression.Operator.REMAINDER)
                require(infix.getRightOperand().resolveConstantExpressionValue() instanceof Number value && value.longValue() != 0 && infix.extendedOperands().isEmpty());
            scalar(infix.getLeftOperand(), reads); scalar(infix.getRightOperand(), reads);
            for (Object operand : infix.extendedOperands()) scalar((Expression) operand, reads);
            return;
        }
        if (e instanceof MethodInvocation call) {
            var binding = call.resolveMethodBinding(); if (binding == null || !Modifier.isStatic(binding.getModifiers())) throw unavailable();
            require(typeReceiver(call));
            for (Object argument : call.arguments()) scalar((Expression) argument, reads);
            pureMethod(binding); return;
        }
        throw unavailable();
    }

    private void pureMethod(IMethodBinding binding) {
        var method = method(binding);
        require(!Modifier.isSynchronized(binding.getModifiers()));
        for (var parameter : binding.getParameterTypes()) require(parameter.isPrimitive());
        inertOwner(binding.getDeclaringClass());
        String key = binding.getMethodDeclaration().getKey(); require(checking.size() < 16 && checking.add(key));
        try {
            for (Object statement : method.getBody().statements()) {
                work.charge(1);
                if (statement instanceof VariableDeclarationStatement declaration) {
                    require(declaration.getType().isPrimitiveType());
                    for (Object fragment : declaration.fragments()) {
                        var variable = (VariableDeclarationFragment) fragment;
                        if (variable.getInitializer() != null) primitive(variable.getInitializer());
                    }
                } else if (statement instanceof ExpressionStatement expression && expression.getExpression() instanceof Assignment assignment) {
                    require(assignment.getLeftHandSide() instanceof SimpleName name && name.resolveBinding() instanceof IVariableBinding local && !local.isField());
                    if (assignment.getOperator() == Assignment.Operator.DIVIDE_ASSIGN || assignment.getOperator() == Assignment.Operator.REMAINDER_ASSIGN)
                        require(assignment.getRightHandSide().resolveConstantExpressionValue() instanceof Number value && value.longValue() != 0);
                    primitive(assignment.getRightHandSide());
                } else if (statement instanceof ReturnStatement result) primitive(result.getExpression());
                else throw unavailable();
            }
        } finally { checking.remove(key); }
    }

    boolean clear(MethodInvocation call, IVariableBinding array) {
        if (call.arguments().size() != 2 || !same(variable((Expression)call.arguments().get(0)), array)
                || !safeConstant((Expression)call.arguments().get(1), work, 0)
                || !(((Expression)call.arguments().get(1)).resolveConstantExpressionValue() instanceof Number zero) || zero.longValue() != 0) return false;
        var binding = call.resolveMethodBinding();
        if (binding == null || !Modifier.isStatic(binding.getModifiers()) || Modifier.isSynchronized(binding.getModifiers()) || !typeReceiver(call)) return false;
        if (jdkFill(binding, array.getType())) return true;
        var method = method(binding);
        if (method.getBody().statements().size() != 1 || !(method.getBody().statements().getFirst() instanceof ExpressionStatement expression)
                || !(expression.getExpression() instanceof MethodInvocation nested) || nested.arguments().size() != 2) return false;
        var target = nested.resolveMethodBinding();
        if (target == null || !typeReceiver(nested) || !jdkFill(target, array.getType())) return false;
        for (int i = 0; i < 2; i++) if (!same(variable((Expression)nested.arguments().get(i)), ((SingleVariableDeclaration)method.parameters().get(i)).resolveBinding())) return false;
        var type = inertOwner(binding.getDeclaringClass());
        work.charge(type.bodyDeclarations().size());
        return type.getFields().length == 0;
    }

    private TypeDeclaration inertOwner(ITypeBinding binding) {
        work.charge(1); String key = binding.getTypeDeclaration().getKey();
        var type = types.get(key); if (type == null) throw unavailable();
        if (inertOwners.contains(key)) return type;
        require(type.getSuperclassType() == null && type.superInterfaceTypes().isEmpty());
        for (var field : type.getFields()) {
            work.charge(1);
            if (Modifier.isStatic(field.getModifiers())) for (Object fragment : field.fragments()) {
                work.charge(1); var variable = (VariableDeclarationFragment) fragment;
                require(variable.resolveBinding().getConstantValue() != null && variable.getInitializer() != null
                    && safeConstant(variable.getInitializer(), work, 0));
            }
        }
        type.accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(Initializer initializer) { throw unavailable(); }
            @Override public boolean visit(AssertStatement statement) { throw unavailable(); }
        });
        inertOwners.add(key); return type;
    }

    private MethodDeclaration method(IMethodBinding binding) {
        var method = methods.get(binding.getMethodDeclaration().getKey());
        if (method == null || method.getBody() == null || binding.isRecovered()) throw unavailable();
        return method;
    }
    private Expression unwrapped(Expression expression) {
        require(expression != null); int depth = 0;
        while (expression instanceof ParenthesizedExpression parenthesized) {
            work.charge(1); require(++depth < 32); expression = parenthesized.getExpression();
        }
        return expression;
    }
    private static boolean typeReceiver(MethodInvocation call) {
        return call.getExpression() == null || call.getExpression() instanceof Name name && name.resolveBinding() instanceof ITypeBinding;
    }
    private static boolean jdkFill(IMethodBinding binding, ITypeBinding array) {
        var type = binding.getDeclaringClass(); var parameters = binding.getParameterTypes();
        return !type.isFromSource() && type.getQualifiedName().equals("java.util.Arrays") && binding.getName().equals("fill") //$NON-NLS-1$ //$NON-NLS-2$
            && parameters.length == 2 && parameters[0].isEqualTo(array) && parameters[1].isEqualTo(array.getElementType());
    }
    /** A folded value never licenses evaluation or removal of a value receiver. */
    static boolean safeConstant(Expression expression, CertificateWork work, int depth) {
        work.charge(1); if (depth > 32 || expression.resolveConstantExpressionValue() == null) return false;
        if (expression instanceof NumberLiteral || expression instanceof BooleanLiteral || expression instanceof CharacterLiteral) return true;
        if (expression instanceof SimpleName name) return name.resolveBinding() instanceof IVariableBinding variable && variable.getConstantValue() != null;
        if (expression instanceof QualifiedName name) return name.getQualifier().resolveBinding() instanceof ITypeBinding;
        if (expression instanceof FieldAccess field) return field.getExpression() instanceof ThisExpression;
        if (expression instanceof ParenthesizedExpression parenthesized) return safeConstant(parenthesized.getExpression(), work, depth + 1);
        if (expression instanceof CastExpression cast) return cast.getType().isPrimitiveType() && safeConstant(cast.getExpression(), work, depth + 1);
        if (expression instanceof PrefixExpression prefix) return safeConstant(prefix.getOperand(), work, depth + 1);
        if (expression instanceof InfixExpression infix) {
            if (!safeConstant(infix.getLeftOperand(), work, depth + 1) || !safeConstant(infix.getRightOperand(), work, depth + 1)) return false;
            for (Object operand : infix.extendedOperands()) if (!safeConstant((Expression) operand, work, depth + 1)) return false;
            return true;
        }
        return false;
    }
    static Expression unwrap(Expression expression) {
        require(expression != null);
        while (expression instanceof ParenthesizedExpression parenthesized) expression = parenthesized.getExpression();
        return expression;
    }
    static IVariableBinding variable(Expression expression) {
        expression = unwrap(expression);
        if (expression instanceof Name name && name.resolveBinding() instanceof IVariableBinding variable) return variable;
        if (expression instanceof FieldAccess field) return field.resolveFieldBinding();
        return null;
    }
    static boolean same(IBinding left, IBinding right) { return left != null && right != null && left.isEqualTo(right); }
    static void require(boolean condition) { if (!condition) throw unavailable(); }
    static IllegalArgumentException unavailable() { return new IllegalArgumentException("UNSUPPORTED_ORDERED_ACCUMULATOR"); } //$NON-NLS-1$
}
