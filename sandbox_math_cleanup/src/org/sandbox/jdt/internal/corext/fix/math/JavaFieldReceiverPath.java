/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaGuardedFieldSource.*;
import static org.sandbox.jdt.internal.corext.fix.math.JavaFieldCallSite.text;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.eclipse.jdt.core.dom.*;

/** One receiver chain from an owned buffer element to a candidate output. The common inputs are evaluated once. */
record JavaFieldReceiverPath(Expression source, String expression, List<Expression> common) {
    static JavaFieldReceiverPath inspect(JavaGuardedFieldSource site, JavaFieldOutParameter.Observer caller,
            ArrayAccess read, JavaFieldObserverEffects effects) {
        ITypeBinding product = caller.value().getType();
        var args = new ArrayList<Expression>();
        Expression current = read;
        String body = "value";
        while (current.getParent() instanceof MethodInvocation invocation) {
            var method = invocation.resolveMethodBinding();
            require(method != null && !method.isRecovered() && !method.isVarargs() && !method.isGenericMethod()
                    && !Modifier.isStatic(method.getModifiers()) && method.getDeclaringClass().isEqualTo(product)
                    && method.getReturnType().isEqualTo(product) && invocation.arguments().size() == 1
                    && method.getParameterTypes()[0].isEqualTo(product) && invocation.typeArguments().isEmpty());
            require(effects.inspect(method).kind() == JavaFieldObserverEffects.ResultKind.FRESH_PRODUCT);
            boolean receiver = invocation.getExpression() == current;
            Expression side = receiver ? arg(invocation, 0) : invocation.getExpression();
            if (side == null) throw unavailable();
            require((receiver || arg(invocation, 0) == current) && side.resolveTypeBinding().isEqualTo(product));
            if (side instanceof SimpleName name) checkLocal(site, caller, name, effects);
            else {
                // Only a leading receiver may do work before the root is consumed. Later arguments may not
                // be evaluated earlier than a possibly throwing dependent operation.
                require(!receiver && current == read && side instanceof MethodInvocation);
                var binding = ((MethodInvocation)side).resolveMethodBinding();
                require(binding != null && effects.inspect(binding).kind() == JavaFieldObserverEffects.ResultKind.FRESH_PRODUCT);
            }
            String parameter = "p" + args.size();
            args.add(side);
            String name = invocation.getName().getIdentifier();
            body = receiver ? body + "." + name + "(" + parameter + ")" : parameter + "." + name + "(" + body + ")";
            current = invocation;
        }
        require(!args.isEmpty() && current.getParent() instanceof Assignment a && a.getRightHandSide() == current);
        return new JavaFieldReceiverPath(current, body, List.copyOf(args));
    }

    private static void checkLocal(JavaGuardedFieldSource site, JavaFieldOutParameter.Observer caller,
            SimpleName read, JavaFieldObserverEffects effects) {
        var binding = variable(read);
        require(!binding.isField() && !binding.isParameter() && binding.isEffectivelyFinal());
        var variable = requireType(site.unit.findDeclaringNode(binding), VariableDeclarationFragment.class);
        var allocation = requireType(variable.getInitializer(), MethodInvocation.class);
        require(allocation.resolveMethodBinding() != null
                && effects.inspect(allocation.resolveMethodBinding()).kind() == JavaFieldObserverEffects.ResultKind.FRESH_PRODUCT);
        // No other code can see the producing object's owned storage before these two conditional uses.
        var allowed = new HashSet<ASTNode>();
        caller.branch().accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { site.work.charge(1); }
            @Override public boolean visit(SimpleName name) {
                if (binding.isEqualTo(name.resolveBinding()) && (onChain(name, caller.onTrue()) || onChain(name, caller.onFalse())))
                    allowed.add(name);
                return true;
            }
        });
        caller.caller().getBody().accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { site.work.charge(1); }
            @Override public boolean visit(SimpleName name) {
                if (!name.isDeclaration() && name.getStartPosition() <= caller.normalization().getStartPosition()
                        && binding.isEqualTo(name.resolveBinding())) require(allowed.contains(name));
                return true;
            }
        });
    }

    private static boolean onChain(SimpleName name, ArrayAccess root) {
        ASTNode current = root;
        while (current.getParent() instanceof MethodInvocation call) {
            if (call.getExpression() == name || call.arguments().contains(name)) return true;
            current = call;
        }
        return false;
    }

    String arguments(String sourceText) {
        return String.join(", ", common.stream().map(node -> text(sourceText, node)).toList());
    }
}
