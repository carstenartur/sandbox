/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.util.HashSet;
import java.util.Set;
import org.eclipse.jdt.core.dom.*;

/** Compile-time values do not authorize deleting effectful qualifiers or unchecked origins. */
final class JavaConstantSource {
    private JavaConstantSource() { }
    static Object value(CompilationUnit unit, Expression expression) { return value(unit, expression, new HashSet<>()); }
    private static Object value(CompilationUnit unit, Expression expression, Set<String> visiting) {
        Object constant = expression.resolveConstantExpressionValue();
        if (constant == null || visiting.size() >= 64 || expression.getLength() > 2_048
                || !JavaSourceContext.chargeSourceWork(unit, expression.getLength())) return null;
        boolean[] pure = {true};
        expression.accept(new ASTVisitor() {
            @Override public boolean preVisit2(ASTNode node) {
                if (node instanceof FieldAccess || node instanceof MethodInvocation || node instanceof ArrayAccess
                        || node instanceof ClassInstanceCreation || node instanceof Assignment || node instanceof PostfixExpression
                        || node instanceof QualifiedName name && !(name.getQualifier().resolveBinding() instanceof ITypeBinding)) pure[0] = false;
                return pure[0];
            }
            @Override public boolean visit(SimpleName name) {
                if (!(name.resolveBinding() instanceof IVariableBinding binding) || binding.getConstantValue() == null) return true;
                if (binding.isRecovered() || binding.getKey() == null || !visiting.add(binding.getKey())) { pure[0] = false; return false; }
                try {
                    ASTNode declaration = unit.findDeclaringNode(binding.getVariableDeclaration());
                    if (declaration instanceof VariableDeclarationFragment fragment && fragment.getInitializer() != null)
                        pure[0] &= value(unit, fragment.getInitializer(), visiting) != null;
                    else if (binding.isField()) pure[0] &= Set.of("java.lang.Byte", "java.lang.Short", "java.lang.Character", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                            "java.lang.Integer", "java.lang.Long", "java.lang.Float", "java.lang.Double", "java.lang.Math") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
                            .contains(binding.getDeclaringClass().getQualifiedName());
                    else pure[0] = false;
                } finally { visiting.remove(binding.getKey()); }
                return pure[0];
            }
        });
        return pure[0] ? constant : null;
    }
}
