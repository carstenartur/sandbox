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

/** Proves the original producer prefix insensitive to its private caller frame and shifted local slots. */
final class JavaFieldProducerPrefix {
    private enum Value { PRIMITIVE, BIG, NULLABLE_BIG, PRODUCT, NULLABLE_PRODUCT }
    private final JavaGuardedFieldSource site;
    private final JavaFieldObserverEffects effects;
    private final ITypeBinding product;
    private final Set<String> activeOwners = new HashSet<>();
    private final Set<String> activeFields = new HashSet<>();
    private final Map<String,Value> fields = new HashMap<>();
    private boolean modulusRead;

    JavaFieldProducerPrefix(JavaGuardedFieldSource site, JavaFieldObserverEffects effects, ITypeBinding product) {
        this.site = site;
        this.effects = effects;
        this.product = product;
    }

    List<String> inspect(JavaFieldCallSite scalar, JavaFieldOutParameter.Observer observer) {
        var method = scalar.caller();
        activeOwners.add(key(method.resolveBinding().getDeclaringClass()));
        var locals = new HashMap<String,Value>();
        var guards = new ArrayList<String>();
        for (int i = 0; i < method.parameters().size(); i++) {
            var formal = ((SingleVariableDeclaration)method.parameters().get(i)).resolveBinding();
            var actual = arg(observer.producer(),i);
            var type = formal.getType();
            if (type.isArray()) {
                require(actual instanceof SimpleName n && observer.buffer().resolveBinding().isEqualTo(n.resolveBinding()));
                continue;
            }
            if (type.isPrimitive()) locals.put(key(formal),Value.PRIMITIVE);
            else if (big(type) || type.isEqualTo(product)) {
                boolean number = big(type);
                if (!number && actual instanceof MethodInvocation call) {
                    require(effects.inspect(call.resolveMethodBinding()).kind() == JavaFieldObserverEffects.ResultKind.FRESH_PRODUCT);
                } else {
                    require(actual instanceof SimpleName n && JavaFieldCallSite.local(n));
                    var guarded = variable(actual);
                    require(guarded.isEffectivelyFinal() || Modifier.isFinal(guarded.getModifiers()));
                    String name = ((SimpleName)actual).getIdentifier();
                    guards.add(name + " != null");
                    if (number) guards.add(name + ".getClass() == java.math.BigInteger.class");
                }
                locals.put(key(formal),number ? Value.BIG : Value.PRODUCT);
                activeOwners.add(key(type));
            } else throw unavailable();
        }
        // Both sides of the guarded call spell the actuals. A lambda, method reference or
        // anonymous/local class would acquire a second linkage or declaration site.
        if (!guards.isEmpty()) for (Object raw : observer.producer().arguments()) {
            var actual = (Expression)raw;
            require(actual instanceof SimpleName n && JavaFieldCallSite.local(n)
                    || actual instanceof NumberLiteral || actual instanceof BooleanLiteral || actual instanceof CharacterLiteral);
        }
        var body = method.getBody().statements();
        for (int i = 0; i < body.size() - 2; i++) statement((Statement)body.get(i),locals);
        return List.copyOf(guards);
    }

    private void statement(Statement statement, Map<String,Value> locals) {
        site.work.charge(1);
        if (statement instanceof VariableDeclarationStatement declaration) {
            declare(declaration,locals);
        } else if (statement instanceof Block block) {
            for (Object s : block.statements()) statement((Statement)s,locals);
        } else if (statement instanceof ExpressionStatement action && action.getExpression() instanceof Assignment a) {
            require(a.getOperator() == Assignment.Operator.ASSIGN && a.getLeftHandSide() instanceof SimpleName n && JavaFieldCallSite.local(n));
            var id = key(variable(a.getLeftHandSide()));
            require(locals.containsKey(id));
            locals.put(id,value(a.getRightHandSide(),locals));
        } else if (statement instanceof IfStatement branch && value(branch.getExpression(),locals) == Value.PRIMITIVE) {
            var yes = new HashMap<>(locals);
            var no = new HashMap<>(locals);
            boolean beforeBranch = modulusRead;
            statement(branch.getThenStatement(),yes);
            boolean afterTrue = modulusRead;
            modulusRead = beforeBranch;
            if (branch.getElseStatement() != null) statement(branch.getElseStatement(),no);
            modulusRead = afterTrue && modulusRead;
            locals.replaceAll((id,v) -> merge(yes.get(id),no.get(id)));
        } else throw unavailable();
    }

    private void declare(VariableDeclarationStatement declaration, Map<String,Value> locals) {
        for (Object fragment : declaration.fragments()) {
            var d = (VariableDeclarationFragment)fragment;
            locals.put(key(d.resolveBinding()),value(d.getInitializer(),locals));
        }
    }

    private Value value(Expression raw, Map<String,Value> locals) {
        site.work.charge(1);
        var expr = unwrap(raw);
        if (expr == null) throw unavailable();
        if (expr instanceof Name) {
            var ref = variable(expr);
            if (ref.isField()) {
                if (activeFields.isEmpty() && key(ref).equals(site.modulusField.key())) modulusRead = true;
                return field(ref);
            }
            var v = locals.get(key(ref));
            require(v != null);
            return v;
        }
        if (expr instanceof NumberLiteral || expr instanceof BooleanLiteral) return Value.PRIMITIVE;
        if (expr instanceof PrefixExpression op && op.getOperator() != PrefixExpression.Operator.INCREMENT
                && op.getOperator() != PrefixExpression.Operator.DECREMENT && value(op.getOperand(),locals) == Value.PRIMITIVE)
            return Value.PRIMITIVE;
        var call = requireType(expr, MethodInvocation.class);
        var binding = call.resolveMethodBinding();
        require(binding != null && !binding.isRecovered());
        if (staticCall(call)) {
            for (Object arg : call.arguments()) require(value((Expression)arg,locals) == Value.PRIMITIVE);
            if (jdk(call,"valueOf","long")) return Value.BIG;
            require(!activeFields.isEmpty() && binding.getReturnType().isEqualTo(product)
                    && effects.inspectFactory(binding).kind()==JavaFieldObserverEffects.ResultKind.FRESH_PRODUCT);
            return Value.PRODUCT;
        }
        var receiver = value(call.getExpression(),locals);
        if (activeFields.isEmpty() && (receiver == Value.NULLABLE_BIG || receiver == Value.NULLABLE_PRODUCT))
            require(call.getExpression() instanceof Name && variable(call.getExpression()).isField());
        if (receiver == Value.BIG || receiver == Value.NULLABLE_BIG) {
            if (jdk(call,"testBit","int") || jdk(call,"shiftRight","int")) {
                require(value(arg(call,0),locals) == Value.PRIMITIVE);
                return binding.getReturnType().isPrimitive() ? Value.PRIMITIVE : Value.BIG;
            }
            require(jdk(call,"multiply",BIG) || jdk(call,"subtract",BIG) || jdk(call,"add",BIG)
                    || jdk(call,"mod",BIG) || jdk(call,"modPow",BIG,BIG) || jdk(call,"equals","java.lang.Object"));
            for (Object arg:call.arguments()) {
                var v = value((Expression)arg,locals);
                require(v == Value.BIG || v == Value.NULLABLE_BIG);
            }
            return binding.getReturnType().isPrimitive() ? Value.PRIMITIVE : Value.BIG;
        }
        require(receiver == Value.PRODUCT || receiver == Value.NULLABLE_PRODUCT);
        for (Object arg:call.arguments()) require(value((Expression)arg,locals) == Value.PRODUCT);
        if (big(binding.getReturnType())) {
            require(modulusRead && effects.inspectExactBig(binding).kind()==JavaFieldObserverEffects.ResultKind.EXACT_BIG);
            return Value.BIG;
        }
        require(binding.getReturnType().isEqualTo(product));
        if (activeFields.isEmpty()) {
            require(modulusRead && effects.inspectPrefixProduct(binding).kind()==JavaFieldObserverEffects.ResultKind.FRESH_PRODUCT);
        } else {
            require(effects.inspect(binding).kind()==JavaFieldObserverEffects.ResultKind.FRESH_PRODUCT);
        }
        return Value.PRODUCT;
    }

    private Value field(IVariableBinding binding) {
        require(Modifier.isStatic(binding.getModifiers()) && Modifier.isFinal(binding.getModifiers()));
        if (binding.getType().isPrimitive() && binding.getConstantValue() != null) return Value.PRIMITIVE;
        if (big(binding.getDeclaringClass())) {
            site.constant(binding,0);
            return Value.BIG;
        }
        String id = key(binding);
        // The enclosing method and nonnull inputs already activated these owners. A new <clinit>
        // at this point could itself inspect the moved frame. Initializer expressions below are
        // examined only to prove the value of an already-read field on successful assignment.
        require(!activeFields.isEmpty() || activeOwners.contains(key(binding.getDeclaringClass())));
        if (fields.containsKey(id)) return fields.get(id);
        if (id.equals(site.modulusField.key())) {
            site.constant(binding,0);
            return Value.NULLABLE_BIG;
        }
        require(activeFields.size()<20 && activeFields.add(id));
        var definition = JavaFieldPrefixDefinitions.of(site,binding);
        var locals = new HashMap<String,Value>();
        for (var d : definition.locals()) declare(d,locals);
        var kind = value(definition.value(),locals);
        require(big(binding.getType()) && (kind == Value.BIG || kind == Value.NULLABLE_BIG)
                || binding.getType().isEqualTo(product) && (kind == Value.PRODUCT || kind == Value.NULLABLE_PRODUCT));
        var result = big(binding.getType()) ? Value.NULLABLE_BIG : Value.NULLABLE_PRODUCT;
        activeFields.remove(id);
        fields.put(id,result);
        return result;
    }

    private static Value merge(Value a, Value b) {
        if (a == b) return a;
        if ((a == Value.BIG || a == Value.NULLABLE_BIG) && (b == Value.BIG || b == Value.NULLABLE_BIG)) return Value.NULLABLE_BIG;
        if ((a == Value.PRODUCT || a == Value.NULLABLE_PRODUCT) && (b == Value.PRODUCT || b == Value.NULLABLE_PRODUCT)) return Value.NULLABLE_PRODUCT;
        throw unavailable();
    }
}
