/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaFieldObserverEffects.check;
import static org.sandbox.jdt.internal.corext.fix.math.JavaGuardedFieldSource.*;
import java.math.BigInteger;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.eclipse.jdt.core.dom.*;

/** An extra observer must not trigger a failing class initializer on a path that used to avoid it. */
final class JavaFieldObserverInitialization {
    private final JavaFieldObserverEffects audit;
    private final Set<String> proved = new HashSet<>();
    private boolean speculativePathChecked;

    JavaFieldObserverInitialization(JavaFieldObserverEffects audit) {
        this.audit = audit;
    }

    /** The prefix has evaluated the modulus. Until its nonnull guard succeeds, a foreign alias can
     * still be null on reentry and is credited only if its own read precedes possible callback code. */
    Set<String> modulusOwners(boolean guardedNonnull) {
        var site = audit.site;
        var prime = fragment(site.method.getBody().statements().getFirst());
        var alias = site.checkedVariable(prime.getInitializer());
        Set<String> owners = new HashSet<>(), fields = new HashSet<>();
        while (alias.getDeclaringClass().isFromSource() && fields.size() < 16 && fields.add(key(alias))) {
            owners.add(key(alias.getDeclaringClass()));
            var declaration = audit.definition(alias, VariableDeclarationFragment.class);
            if (!(unwrap(declaration.getInitializer()) instanceof Name name)
                    || !(name.resolveBinding() instanceof IVariableBinding next) || !next.isField()
                    || !Modifier.isStatic(next.getModifiers()) || !big(next.getType()) || (!guardedNonnull && !firstActiveRead(declaration))) break;
            alias = next;
        }
        return owners;
    }

    private boolean firstActiveRead(VariableDeclarationFragment declaration) {
        if (!(declaration.getParent().getParent() instanceof TypeDeclaration type)) return false;
        var owner = type.resolveBinding();
        if (owner == null || !JavaGuardedFieldEffects.plainClass(owner)) return false;
        for (Object member : type.bodyDeclarations()) {
            audit.site.work.charge(1);
            if (member instanceof Initializer init && Modifier.isStatic(init.getModifiers()) && !init.getBody().statements().isEmpty()) return false;
            if (member instanceof FieldDeclaration field && Modifier.isStatic(field.getModifiers())) {
                for (Object item : field.fragments()) {
                    var part = (VariableDeclarationFragment)item;
                    audit.site.work.charge(1);
                    if (part == declaration) return true;
                    var binding = part.resolveBinding();
                    if (part.getInitializer() != null && (binding == null || binding.getConstantValue() == null)) return false;
                }
            }
        }
        return false;
    }

    private void checkSpeculativePath() {
        var site = audit.site;
        proved.add(key(site.method.resolveBinding().getDeclaringClass()));
        proved.addAll(modulusOwners(true));
        // The guarded caller proves that every original return uses this same factory. Its first
        // unconditional static call is reached regardless of the chosen representative, provided all
        // preceding expressions are total local reads, constants or constant-sized allocations.
        var factory = site.sink.resolveMethodBinding();
        proved.add(key(factory.getDeclaringClass()));
        var declaration = audit.definition(factory, MethodDeclaration.class);
        if (declaration.getBody() == null) return;
        for (Object item : declaration.getBody().statements()) {
            site.work.charge(1);
            if (item instanceof VariableDeclarationStatement vars && ((List<?>)vars.fragments()).stream().allMatch(
                    v -> localValue(((VariableDeclarationFragment)v).getInitializer()))) continue;
            if (item instanceof ExpressionStatement statement && statement.getExpression() instanceof MethodInvocation call
                    && audit.staticCallBound(call) && ((List<?>)call.arguments()).stream().allMatch(arg -> localValue((Expression)arg)))
                proved.add(key(call.resolveMethodBinding().getDeclaringClass()));
            break;
        }
    }

    void requireSafeInitialization(ITypeBinding owner) {
        if (!speculativePathChecked) {
            speculativePathChecked = true;
            checkSpeculativePath();
        }
        if (!proved.add(key(owner))) return;
        check(proved.size() <= 64, "class initialization bound");
        var declaration = audit.definition(owner, TypeDeclaration.class);
        check(JavaGuardedFieldEffects.plainClass(declaration.resolveBinding()), "inherited class initialization");
        for (Object item : declaration.bodyDeclarations()) {
            audit.site.work.charge(1);
            check(!(item instanceof Initializer init && Modifier.isStatic(init.getModifiers()) && !init.getBody().statements().isEmpty()),
                    "conditionally activated initializer block");
            if (item instanceof FieldDeclaration field && Modifier.isStatic(field.getModifiers())) {
                for (Object part : field.fragments()) {
                    var initializer = ((VariableDeclarationFragment)part).getInitializer();
                    check(initializer == null || total(initializer), "conditionally activated initializer " + owner.getName());
                }
            }
        }
    }

    private boolean literalValue(Expression expression) {
        audit.site.work.charge(1);
        return expression.resolveConstantExpressionValue() != null;
    }

    private boolean localValue(Expression expression) {
        audit.site.work.charge(1);
        if (expression == null) return false;
        var e = unwrap(expression);
        return e instanceof SimpleName n && n.resolveBinding() instanceof IVariableBinding v && !v.isField()
            || total(e);
    }

    private boolean total(Expression expression) {
        audit.site.work.charge(1);
        Expression e = unwrap(expression);
        if (e.resolveConstantExpressionValue() != null || e instanceof NullLiteral) return true;
        if (e instanceof ArrayInitializer init)
            return ((List<?>)init.expressions()).stream().allMatch(item -> literalValue((Expression)item));
        if (e instanceof ArrayCreation creation && JavaGuardedFieldEffects.primitiveArray(creation.resolveTypeBinding())) {
            if (creation.getInitializer() != null) return total(creation.getInitializer());
            return creation.dimensions().size() == 1
                    && ((Expression)creation.dimensions().getFirst()).resolveConstantExpressionValue() instanceof Integer size && size >= 0;
        }
        if (e instanceof MethodInvocation call && jdk(call, "valueOf", "long") && audit.staticCallBound(call))
            return arg(call, 0).resolveConstantExpressionValue() instanceof Number;
        if (e instanceof ClassInstanceCreation creation && big(creation.resolveTypeBinding())
                && creation.getExpression() == null && creation.getAnonymousClassDeclaration() == null
                && (creation.arguments().size() == 1 || creation.arguments().size() == 2)
                && ((Expression)creation.arguments().getFirst()).resolveConstantExpressionValue() instanceof String digits
                && digits.length() <= 4096) {
            int radix = 10;
            if (creation.arguments().size() == 2) {
                if (!(((Expression)creation.arguments().getLast()).resolveConstantExpressionValue() instanceof Integer r)) return false;
                radix = r;
            }
            try { new BigInteger(digits, radix); return true; }
            catch (NumberFormatException invalid) { return false; }
        }
        return false;
    }
}
