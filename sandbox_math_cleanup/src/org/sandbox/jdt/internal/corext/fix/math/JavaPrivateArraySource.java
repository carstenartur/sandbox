/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.util.HashSet;
import java.util.Set;
import org.eclipse.jdt.core.dom.*;
import de.regelsuche.sdk.optimization.NumericKind;

/** Binding-checked, bounded primitives shared by the private-array source consumers. */
final class JavaPrivateArraySource {
    record Local(VariableDeclarationStatement declaration, VariableDeclarationFragment variable,
            ArrayCreation creation, IVariableBinding binding, String elementType, int cells) { }
    private JavaPrivateArraySource() { }

    static Local local(Object statement, MathCleanUpOptions options) {
        if (!(statement instanceof VariableDeclarationStatement declaration) || declaration.fragments().size() != 1
                || !plainModifiers(declaration)
                || !(declaration.fragments().getFirst() instanceof VariableDeclarationFragment variable)
                || !(variable.getInitializer() instanceof ArrayCreation creation)
                || creation.getInitializer() != null || creation.dimensions().size() != 1) return null;
        if (declaration.getType() instanceof ArrayType arrayType)
            for (Object value : arrayType.dimensions()) if (!((Dimension) value).annotations().isEmpty()) return null;
        for (Object value : variable.extraDimensions()) if (!((Dimension) value).annotations().isEmpty()) return null;
        var binding = variable.resolveBinding();
        var type = binding == null ? null : binding.getType();
        if (binding == null || binding.isRecovered() || type == null || type.isRecovered()
                || !type.isArray() || type.getDimensions() != 1 || !type.getElementType().isPrimitive()) return null;
        String element = type.getElementType().getName();
        NumericKind kind = switch (element) {
            case "int" -> NumericKind.INT; //$NON-NLS-1$
            case "long" -> NumericKind.LONG; //$NON-NLS-1$
            default -> null;
        };
        if (kind == null || !options.kinds().contains(kind)
                || !(((Expression) creation.dimensions().getFirst()).resolveConstantExpressionValue() instanceof Integer cells)
                || cells < 1 || cells > 64) return null;
        return new Local(declaration, variable, creation, binding, element, cells);
    }

    static boolean same(ASTNode expression, IVariableBinding binding) {
        return binding != null && expression instanceof SimpleName name && binding.isEqualTo(name.resolveBinding());
    }

    private static boolean plainModifiers(VariableDeclarationStatement declaration) {
        for (Object value : declaration.modifiers()) if (!(value instanceof Modifier modifier) || !modifier.isFinal()) return false;
        return true;
    }

    static int cell(ArrayAccess access, Local local) {
        if (!same(access.getArray(), local.binding())
                || !(access.getIndex().resolveConstantExpressionValue() instanceof Integer index)
                || index < 0 || index >= local.cells()) throw rejected();
        return index;
    }

    static boolean primitiveLocal(SimpleName name) {
        return name.resolveBinding() instanceof IVariableBinding binding && !binding.isRecovered() && !binding.isField()
                && binding.getType().isPrimitive();
    }

    static Set<String> names(CompilationUnit ast, JavaValueSourceSummary.Work work) {
        var names = new HashSet<String>();
        ast.accept(new ASTVisitor() {
            @Override public boolean preVisit2(ASTNode node) { work.charge(1); return true; }
            @Override public boolean visit(SimpleName name) { names.add(name.getIdentifier()); return true; }
        });
        return names;
    }

    static String fresh(Set<String> names, String preferred) {
        String result = preferred;
        for (int i = 1; !names.add(result); i++) result = preferred + i;
        return result;
    }

    static boolean overlaps(int first, int size, int second, int otherSize) {
        return first < (long) second + otherSize && second < (long) first + size;
    }

    static String text(String source, ASTNode node) {
        return source.substring(node.getStartPosition(), node.getStartPosition() + node.getLength());
    }

    static boolean noComments(CompilationUnit ast, ASTNode replaced, JavaValueSourceSummary.Work work) {
        for (Object value : ast.getCommentList()) {
            work.charge(1);
            var comment = (Comment) value;
            if (overlaps(comment.getStartPosition(), comment.getLength(), replaced.getStartPosition(), replaced.getLength())) return false;
        }
        return true;
    }

    static IllegalArgumentException rejected() { return new IllegalArgumentException("PRIVATE_ARRAY_SOURCE_UNSUPPORTED"); } //$NON-NLS-1$
}
