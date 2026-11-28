/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaGuardedFieldSource.*;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.jdt.core.dom.*;

/** Quotes the expression assigned to a source-declared static final after its assignment completes.
 * Reentrant class initialization can read the default value of a field before either form of assignment. */
final class JavaFieldPrefixDefinitions {
    record Definition(List<VariableDeclarationStatement> locals, Expression value) {
        Definition { locals = List.copyOf(locals); }
    }

    private JavaFieldPrefixDefinitions() {}

    static Definition of(JavaGuardedFieldSource site, IVariableBinding field) {
        site.work.charge(1);
        if (field == null) throw unavailable();
        require(!field.isRecovered() && field.isField() && field.getDeclaringClass() != null
                && field.getDeclaringClass().isFromSource() && Modifier.isStatic(field.getModifiers()) && Modifier.isFinal(field.getModifiers()));
        var definition = site.definition(field.getVariableDeclaration());
        require(definition != null);
        var fragment = requireType(definition.declaration(), VariableDeclarationFragment.class);
        var member = requireType(fragment.getParent(), FieldDeclaration.class);
        var owner = requireType(member.getParent(), TypeDeclaration.class);
        var current = fragment.resolveBinding();
        require(current != null && !current.isRecovered() && key(current).equals(key(field.getVariableDeclaration()))
                && current.getType().isEqualTo(field.getType()) && current.getModifiers() == field.getModifiers()
                && key(owner.resolveBinding()).equals(key(field.getDeclaringClass().getTypeDeclaration())));
        for (ASTNode enclosing = owner; !(enclosing instanceof CompilationUnit); enclosing = enclosing.getParent()) {
            site.work.charge(1);
            require(enclosing instanceof TypeDeclaration named && named.resolveBinding() != null
                    && !named.resolveBinding().isRecovered() && !named.resolveBinding().isLocal());
        }
        site.definitions.add(key(current));
        if (fragment.getInitializer() != null) return new Definition(List.of(), fragment.getInitializer());

        var finder = new AssignmentFinder(site, current);
        for (Object item : owner.bodyDeclarations()) {
            site.work.charge(1);
            if (item instanceof BodyDeclaration body && Modifier.isStatic(body.getModifiers())
                    && (body instanceof Initializer || body instanceof FieldDeclaration)) body.accept(finder);
        }
        var assignment = finder.found;
        require(assignment != null);
        var statement = requireType(assignment.getParent(), ExpressionStatement.class);
        var block = requireType(statement.getParent(), Block.class);
        var initializer = requireType(block.getParent(), Initializer.class);
        require(initializer.getParent() == owner && Modifier.isStatic(initializer.getModifiers()));
        var locals = new ArrayList<VariableDeclarationStatement>();
        for (Object preceding : block.statements()) {
            site.work.charge(1);
            if (preceding == statement) break;
            var declaration = requireType(preceding, VariableDeclarationStatement.class);
            require(declaration.fragments().size() == 1);
            var local = (VariableDeclarationFragment)declaration.fragments().getFirst();
            var binding = local.resolveBinding();
            require(binding != null && !binding.isRecovered() && !binding.isField() && !binding.isParameter()
                    && (binding.isEffectivelyFinal() || Modifier.isFinal(binding.getModifiers())) && local.getInitializer() != null);
            locals.add(declaration);
        }
        return new Definition(locals, assignment.getRightHandSide());
    }

    private static final class AssignmentFinder extends ASTVisitor {
        private final JavaGuardedFieldSource site;
        private final IVariableBinding field;
        private Assignment found;
        AssignmentFinder(JavaGuardedFieldSource site, IVariableBinding field) { this.site = site; this.field = field; }
        @Override public void preVisit(ASTNode node) { site.work.charge(1); }
        @Override public boolean visit(SimpleName name) {
            if (!name.getIdentifier().equals(field.getName()) || name.isDeclaration()) return true;
            var resolved = name.resolveBinding();
            require(resolved != null && !resolved.isRecovered());
            if (!field.isEqualTo(resolved)) return true;
            Expression expression = name;
            if (name.getParent() instanceof QualifiedName q && q.getName() == name) expression = q;
            else if (name.getParent() instanceof FieldAccess access && access.getName() == name) expression = access;
            else if (name.getParent() instanceof SuperFieldAccess access && access.getName() == name) expression = access;
            if (JavaFieldObserverEffects.writes(expression)) {
                require(found == null && expression == name && name.getParent() instanceof Assignment a
                        && a.getLeftHandSide() == name && a.getOperator() == Assignment.Operator.ASSIGN);
                found = (Assignment)name.getParent();
            }
            return true;
        }
    }
}
