/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.eclipse.jdt.core.dom.*;

/** Source scope, collision checks and resolved declaration of a separately compiled byte-table kernel. */
final class JavaTableKernelMethod {
    private static final String STEM = "interchangeKernel"; //$NON-NLS-1$
    private JavaTableKernelMethod() {}

    static MethodDeclaration host(Statement source, JavaValueSourceSummary.Work work) {
        for (ASTNode scope = source; scope != null; scope = scope.getParent()) {
            work.charge(1);
            if (scope instanceof MethodDeclaration method) {
                require(!method.isConstructor() && method.getBody() != null && method.getParent() instanceof TypeDeclaration);
                var owner = (TypeDeclaration)method.getParent();
                require(!owner.isInterface() && owner.resolveBinding() != null && !owner.resolveBinding().isRecovered()
                        && method.resolveBinding() != null && !method.resolveBinding().isRecovered());
                require(owner.isPackageMemberTypeDeclaration() || owner.isMemberTypeDeclaration()
                        && Modifier.isStatic(owner.resolveBinding().getModifiers()));
                for (ASTNode parent = owner.getParent(); !(parent instanceof CompilationUnit); parent = parent.getParent()) {
                    work.charge(1);
                    require(parent instanceof TypeDeclaration outer && !outer.isInterface()
                            && !outer.isLocalTypeDeclaration());
                }
                return method;
            }
            require(!(scope instanceof AbstractTypeDeclaration || scope instanceof AnonymousClassDeclaration
                    || scope instanceof Initializer || scope instanceof LambdaExpression));
        }
        throw unavailable();
    }

    static String freshName(MethodDeclaration host, JavaValueSourceSummary.Work work) {
        return freshName(host, STEM, work);
    }

    static String freshName(MethodDeclaration host, String stem, JavaValueSourceSummary.Work work) {
        var used = new HashSet<String>();
        var hierarchy = new HashSet<String>();
        var unit = (CompilationUnit)host.getRoot();
        unit.accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(SimpleName name) { used.add(name.getIdentifier()); return true; }
        });
        collectMembers(((TypeDeclaration)host.getParent()).resolveBinding(), null, used, hierarchy, work);
        for (Object entry : unit.imports()) {
            var imp = (ImportDeclaration)entry;
            if (imp.isStatic() && imp.isOnDemand()) {
                var binding = imp.getName().resolveBinding();
                require(binding instanceof ITypeBinding);
                collectMembers((ITypeBinding)binding, null, used, hierarchy, work);
            }
        }
        String name = stem;
        for (int suffix = 2; used.contains(name); suffix++) {
            work.charge(1);
            name = stem + suffix;
        }
        return name;
    }

    /** Require one exact, directly following sibling method. The caller independently replays its actual arguments and body. */
    static MethodDeclaration target(MethodInvocation call, MethodDeclaration host, JavaValueSourceSummary.Work work) {
        require(call.getParent() instanceof ExpressionStatement statement && statement.getExpression() == call);
        var actualHost = host((ExpressionStatement)call.getParent(), work);
        require(same(actualHost.resolveBinding(), host.resolveBinding()));
        var owner = (TypeDeclaration)actualHost.getParent();
        List<?> members = owner.bodyDeclarations();
        work.charge(1L + members.size());
        int index = members.indexOf(actualHost) + 1;
        require(index > 0 && index < members.size() && members.get(index) instanceof MethodDeclaration);
        var target = (MethodDeclaration)members.get(index);
        var method = target.resolveBinding();
        require(method != null && !method.isRecovered() && !method.isConstructor()
                && same(call.resolveMethodBinding(), method) && target.getBody() != null
                && method.getModifiers() == (Modifier.PRIVATE | Modifier.STATIC) && target.modifiers().size() == 2
                && target.typeParameters().isEmpty() && target.thrownExceptionTypes().isEmpty()
                && target.getReceiverType() == null && target.extraDimensions().isEmpty() && !method.isVarargs()
                && call.typeArguments().isEmpty() && call.arguments().size() == 8 && target.parameters().size() == 8);
        require(call.getExpression() == null || call.getExpression() instanceof Name qualifier
                && qualifier.resolveBinding() instanceof ITypeBinding type && type.isEqualTo(owner.resolveBinding()));
        require(plainPrimitive(target.getReturnType2(), PrimitiveType.VOID));
        for (int i = 0; i < 8; i++) {
            var p = (SingleVariableDeclaration)target.parameters().get(i);
            require(p.modifiers().isEmpty() && !p.isVarargs() && p.extraDimensions().isEmpty() && p.resolveBinding() != null);
            if (i == 0 || i == 1 || i == 2 || i == 4) {
                require(p.getType() instanceof ArrayType array && array.getDimensions() == 2
                        && plainPrimitive(array.getElementType(), PrimitiveType.BYTE)
                        && plainDimensions(array));
            } else require(plainPrimitive(p.getType(), PrimitiveType.INT));
            var actual = ((Expression)call.arguments().get(i)).resolveTypeBinding();
            require(actual != null && actual.isEqualTo(p.resolveBinding().getType()));
        }
        var collisions = new HashSet<String>();
        collectMembers(owner.resolveBinding(), method, collisions, new HashSet<>(), work);
        require(!collisions.contains(target.getName().getIdentifier()));
        return target;
    }

    private static boolean plainDimensions(ArrayType array) {
        for (Object dimension : array.dimensions()) if (!((Dimension)dimension).annotations().isEmpty()) return false;
        return true;
    }

    private static boolean plainPrimitive(Type node, PrimitiveType.Code expected) {
        return node instanceof PrimitiveType primitive && primitive.getPrimitiveTypeCode() == expected && primitive.annotations().isEmpty();
    }

    private static boolean same(IMethodBinding a, IMethodBinding b) {
        return a != null && b != null && !a.isRecovered() && !b.isRecovered()
                && a.getMethodDeclaration().isEqualTo(b.getMethodDeclaration());
    }

    private static void collectMembers(ITypeBinding start, IMethodBinding except, Set<String> names,
            Set<String> visited, JavaValueSourceSummary.Work work) {
        require(start != null);
        var next = new ArrayDeque<ITypeBinding>();
        next.add(start);
        while (!next.isEmpty()) {
            work.charge(1);
            var type = next.removeFirst().getTypeDeclaration();
            require(!type.isRecovered() && type.getKey() != null);
            if (!visited.add(type.getKey())) continue;
            for (var method : type.getDeclaredMethods()) {
                work.charge(1);
                require(!method.isRecovered());
                if (!same(method, except)) names.add(method.getName());
            }
            for (var field : type.getDeclaredFields()) { work.charge(1); names.add(field.getName()); }
            for (var nested : type.getDeclaredTypes()) { work.charge(1); names.add(nested.getName()); }
            if (type.getSuperclass() != null) next.addLast(type.getSuperclass());
            for (var parent : type.getInterfaces()) next.addLast(parent);
        }
    }

    private static void require(boolean valid) { if (!valid) throw unavailable(); }
    private static IllegalArgumentException unavailable() { return new IllegalArgumentException("UNPROVED_TABLE_KERNEL_METHOD"); } //$NON-NLS-1$
}
