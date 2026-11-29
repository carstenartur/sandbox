/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaGuardedFieldSource.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.eclipse.jdt.core.dom.*;

/** Conditional on stable borrowed values and a fallback on RuntimeException before publication.
 * Fresh results contain only final primitive fields or caller-owned, one-dimensional primitive arrays. */
final class JavaFieldObserverEffects {
    enum ResultKind { PRIMITIVE, FRESH_PRODUCT, EXACT_BIG }
    record Result(ResultKind kind, List<IVariableBinding> fields) {
        Result { fields = List.copyOf(fields); }
    }

    final JavaGuardedFieldSource site;
    private final JavaGuardedFieldEffects effects;
    private JavaGuardedFieldEffects prefixEffects;
    private boolean failed;
    private final Set<String> checked = new HashSet<>();
    private final Map<String,List<IVariableBinding>> layouts = new HashMap<>();
    final JavaFieldObserverInitialization initialization;

    JavaFieldObserverEffects(JavaGuardedFieldSource site) {
        this.site = site;
        initialization = new JavaFieldObserverInitialization(this);
        effects = new JavaGuardedFieldEffects(site, this, false);
    }

    Result inspect(IMethodBinding binding) {
        check(binding != null && !Modifier.isStatic(binding.getModifiers()) && !binding.isConstructor(), "instance observer");
        return inspect(binding, false);
    }

    /** All BigInteger arguments must be nonnull, exact JDK instances at the Java call site. */
    Result inspectFactory(IMethodBinding binding) {
        check(binding != null && Modifier.isStatic(binding.getModifiers()) && !binding.isConstructor(), "static factory");
        return inspect(binding, true);
    }

    /** A nonnull receiver invokes this original getter after the original modulus-field read.
     * Every successful result is a nonnull, exact JDK BigInteger. A throwing callee retains its
     * original implementation. No factory or speculative observer is assumed to have executed. */
    Result inspectExactBig(IMethodBinding binding) {
        return inspectPrefix(binding, ResultKind.EXACT_BIG);
    }

    /** The original prefix calls this instance method after the modulus-field read. Its nonnull
     * receiver and nonprimitive arguments must be stable products. */
    Result inspectPrefixProduct(IMethodBinding binding) {
        return inspectPrefix(binding, ResultKind.FRESH_PRODUCT);
    }

    private Result inspectPrefix(IMethodBinding binding, ResultKind required) {
        check(!failed, "discard a rejected audit session");
        try {
            if (binding == null) throw new IllegalArgumentException("Unbound prefix method");
            check(!Modifier.isStatic(binding.getModifiers()) && !binding.isConstructor(), "bound prefix method");
            if (prefixEffects == null) prefixEffects = new JavaGuardedFieldEffects(site, this, true);
            if (required == ResultKind.EXACT_BIG) {
                check(binding.getParameterTypes().length == 0 && big(binding.getReturnType()), "exact integer getter");
                return prefixEffects.exactBig(binding);
            }
            for (var type : binding.getParameterTypes()) check(type.isPrimitive() || type.isClass() && !big(type), "prefix product argument");
            var output = prefixEffects.observer(binding, false);
            check(output.kind() == ResultKind.FRESH_PRODUCT, "prefix result is not a fresh product");
            return output;
        } catch (RuntimeException failure) {
            failed = true;
            throw failure;
        }
    }

    private Result inspect(IMethodBinding binding, boolean factory) {
        check(!failed, "discard a rejected audit session");
        try {
            return effects.observer(binding, factory);
        } catch (RuntimeException failure) {
            failed = true;
            throw failure;
        }
    }

    <T extends ASTNode> T definition(IBinding binding, Class<T> type) {
        site.work.charge(1);
        var def = site.definition(binding);
        check(def != null && type.isInstance(def.declaration()), "source declaration unavailable");
        site.definitions.add(key(binding));
        return type.cast(def.declaration());
    }

    void target(IMethodBinding binding) {
        site.work.charge(1);
        check(binding != null && !binding.isRecovered() && !binding.isGenericMethod() && !binding.isVarargs(), "unresolved dispatch");
        if (!checked.add(key(binding))) return;
        IMethodBinding current = definition(binding.getMethodDeclaration(), MethodDeclaration.class).resolveBinding();
        if (current == null) throw new IllegalArgumentException("Unresolved observer method declaration");
        check(!current.isRecovered() && key(current).equals(key(binding))
            && current.getModifiers() == binding.getModifiers() && !Modifier.isNative(current.getModifiers())
            && !Modifier.isSynchronized(current.getModifiers()), "changed or opaque dispatch");
        var before = binding.getDeclaringClass();
        var fresh = current.getDeclaringClass();
        check(JavaGuardedFieldEffects.plainClass(before) && JavaGuardedFieldEffects.plainClass(fresh)
            && before.getModifiers() == fresh.getModifiers(), "inherited dispatch");
        // Include all same-name overloads: an added more specific source overload invalidates a stale call binding.
        check(overloads(before, binding).equals(overloads(fresh, current)), "changed overload set");
        check(Modifier.isStatic(current.getModifiers()) || current.isConstructor() || Modifier.isFinal(fresh.getModifiers()), "virtual target");
    }

    private Map<String,Integer> overloads(ITypeBinding owner, IMethodBinding target) {
        Map<String,Integer> result = new HashMap<>();
        for (IMethodBinding member : owner.getDeclaredMethods()) {
            site.work.charge(1);
            if (member.getName().equals(target.getName())) result.put(key(member), member.getModifiers());
        }
        return result;
    }

    boolean staticCallBound(MethodInvocation call) {
        var method = call.resolveMethodBinding();
        if (!staticCall(call)) return false;
        var owner = method.getDeclaringClass();
        boolean direct = site.directOwner(call, call.getExpression(), owner, true);
        // External bodies have just been parsed from receipt-bound sources. For JDK intrinsics
        // use the actual non-recovered binding; no evaluated receiver may be discarded.
        if (!direct && !owner.isFromSource() && call.getRoot() != site.unit && call.getExpression() instanceof Name name
                && owner.isEqualTo(name.resolveBinding())) {
            direct = name.getFullyQualifiedName().equals(owner.getQualifiedName())
                || name.isSimpleName() && owner.getQualifiedName().equals("java.lang." + name.getFullyQualifiedName());
        }
        if (!direct) return false;
        if (method.getDeclaringClass().isFromSource()) target(method);
        return true;
    }

    List<IVariableBinding> fields(ITypeBinding type) {
        String id = key(type);
        var found = layouts.get(id);
        if (found != null) return found;
        var declared = definition(type.getTypeDeclaration(), TypeDeclaration.class);
        check(Modifier.isFinal(declared.getModifiers()) && JavaGuardedFieldEffects.plainClass(declared.resolveBinding()), "nonfinal product layout");
        for (MethodDeclaration method : declared.getMethods()) {
            site.work.charge(1);
            check(!method.getName().getIdentifier().equals("finalize") || !method.parameters().isEmpty(), "observable product finalization");
        }
        List<IVariableBinding> result = new ArrayList<>();
        for (FieldDeclaration field : declared.getFields()) {
            site.work.charge(1);
            if (Modifier.isStatic(field.getModifiers())) continue;
            check(Modifier.isFinal(field.getModifiers()) && !Modifier.isVolatile(field.getModifiers()), "mutable product layout");
            for (Object item : field.fragments()) {
                var f = (VariableDeclarationFragment)item;
                var v = f.resolveBinding();
                check(v != null && !v.isRecovered() && f.getInitializer() == null
                    && (v.getType().isPrimitive() || JavaGuardedFieldEffects.primitiveArray(v.getType())), "unproved product field");
                result.add(v);
            }
        }
        var layout = List.copyOf(result);
        layouts.put(id, layout);
        return layout;
    }

    /** The only counter update is ++ and a stable int upper bound is exclusive, so increment cannot wrap. */
    void finite(ForStatement loop) {
        check(loop.initializers().size() == 1 && loop.initializers().getFirst() instanceof VariableDeclarationExpression, "loop initialization");
        var declaration = (VariableDeclarationExpression)loop.initializers().getFirst();
        check(declaration.fragments().size() == 1, "loop variable");
        var variable = ((VariableDeclarationFragment)declaration.fragments().getFirst()).resolveBinding();
        check(variable != null && "int".equals(variable.getType().getQualifiedName()), "integer loop");
        var condition = requireType(unwrap(loop.getExpression()), InfixExpression.class);
        check(condition.getOperator() == InfixExpression.Operator.LESS && condition.extendedOperands().isEmpty()
            && sameLocal(condition.getLeftOperand(), variable), "loop comparison");
        Expression bound = unwrap(condition.getRightOperand());
        boolean stable = bound.resolveConstantExpressionValue() instanceof Integer
            || bound instanceof SimpleName n && n.resolveBinding() instanceof IVariableBinding v && !v.isField() && v.isEffectivelyFinal()
                && "int".equals(v.getType().getQualifiedName());
        check(stable && loop.updaters().size() == 1, "unstable loop bound");
        var update = loop.updaters().getFirst();
        check(update instanceof PrefixExpression pre && pre.getOperator() == PrefixExpression.Operator.INCREMENT
                && sameLocal(pre.getOperand(), variable)
            || update instanceof PostfixExpression post && post.getOperator() == PostfixExpression.Operator.INCREMENT
                && sameLocal(post.getOperand(), variable), "loop progress");
        loop.getBody().accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { site.work.charge(1); }
            @Override public boolean visit(SimpleName name) {
                if (variable.isEqualTo(name.resolveBinding())) check(!writes(name), "modified loop counter");
                return true;
            }
        });
    }

    static boolean sameLocal(Expression e, IVariableBinding v) {
        return unwrap(e) instanceof SimpleName n && v.isEqualTo(n.resolveBinding());
    }

    static boolean writes(Expression e) {
        while (e.getParent() instanceof ParenthesizedExpression p) e = p;
        var parent = e.getParent();
        return parent instanceof Assignment a && a.getLeftHandSide() == e
            || parent instanceof PostfixExpression
            || parent instanceof PrefixExpression p && (p.getOperator() == PrefixExpression.Operator.INCREMENT
                || p.getOperator() == PrefixExpression.Operator.DECREMENT);
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException("Unproved observer effect: " + message);
    }
}
