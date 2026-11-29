/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaGuardedFieldSource.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.eclipse.jdt.core.dom.*;

/** Positive summary for the complete two-coordinate factory, including uses after coordinate erasure.
 * The summary tracks ownership at each actual argument. Only private storage allocated by this call
 * can be written. A factory cannot observe an enclosing frame or invoke an unchecked callback.
 * The source-refactoring contract covers values, exception types/messages and relevant ordered
 * effects. Diagnostic source/bytecode positions and external inspection of those positions are
 * outside that contract; a propagated exception can expose a relocated caller line. */
final class JavaGuardedFieldEffects {
    private enum Value { PRIMITIVE, BIG, BIG_OR_NULL, OWNED_ARRAY, READ_ARRAY, PRODUCT, BORROWED_PRODUCT, STRING, NIL, VOID }
    private record Call(String binding, List<Value> arguments) {}
    private final JavaGuardedFieldSource site;
    private final JavaFieldObserverEffects observer;
    private final boolean prefix;
    private final JavaFieldPrivateArrays arrays;
    private final Map<Call,Value> summaries = new HashMap<>();
    private final Set<Call> active = new HashSet<>();
    private final Set<String> initialized;
    private final Map<String,Optional<Object>> primitiveFields = new HashMap<>();

    JavaGuardedFieldEffects(JavaGuardedFieldSource site) {
        this(site, null, false);
    }
    JavaGuardedFieldEffects(JavaGuardedFieldSource site, JavaFieldObserverEffects observer, boolean prefix) {
        this.site = site;
        this.observer = observer;
        this.prefix = prefix;
        arrays = observer == null ? null : new JavaFieldPrivateArrays(observer, this);
        // Non-null pinned constants have completed their admitted initializer/alias chains.
        if (prefix) {
            initialized = Objects.requireNonNull(observer).initialization.modulusOwners(false);
        } else {
            initialized = new HashSet<>(site.constantOwners);
            initialized.add(key(site.method.resolveBinding().getDeclaringClass()));
        }
    }

    void check(IMethodBinding factory) { invoke(factory, List.of(Value.BIG, Value.BIG)); }

    JavaFieldObserverEffects.Result observer(IMethodBinding binding, boolean factory) {
        observer.target(binding);
        var args = new ArrayList<Value>();
        for (var type : binding.getParameterTypes()) {
            if (type.isPrimitive()) args.add(Value.PRIMITIVE);
            else if (big(type) && factory) args.add(Value.BIG);
            else if (primitiveArray(type) && !factory) args.add(Value.READ_ARRAY);
            else {
                check(!factory, "guarded factory input type");
                observer.fields(type);
                args.add(Value.BORROWED_PRODUCT);
            }
        }
        var output = invoke(binding, args);
        if (output == Value.PRIMITIVE && binding.getReturnType().isPrimitive() && !factory)
            return new JavaFieldObserverEffects.Result(JavaFieldObserverEffects.ResultKind.PRIMITIVE, List.of());
        check(output == Value.PRODUCT, "observer result is not fresh");
        return new JavaFieldObserverEffects.Result(JavaFieldObserverEffects.ResultKind.FRESH_PRODUCT, observer.fields(binding.getReturnType()));
    }

    JavaFieldObserverEffects.Result exactBig(IMethodBinding binding) {
        check(invoke(binding, List.of()) == Value.BIG, "getter can return a null or inexact integer");
        return new JavaFieldObserverEffects.Result(JavaFieldObserverEffects.ResultKind.EXACT_BIG, List.of());
    }

    void requirePrivateAllocation(VariableDeclarationFragment field) {
        check(field.getInitializer() != null && new Scope(null, null).expression(field.getInitializer()) == Value.OWNED_ARRAY,
            "static array is not a fresh allocation");
    }

    private Value invoke(IMethodBinding target, List<Value> arguments) {
        check(target != null && !target.isRecovered() && !target.isVarargs(), "unresolved call");
        var method = target.getMethodDeclaration();
        var owner = method.getDeclaringClass();
        if (observer != null) observer.target(method);
        check(owner.isFromSource() && (method.isConstructor() || Modifier.isStatic(method.getModifiers()) || observer != null && Modifier.isFinal(owner.getModifiers()))
                && !Modifier.isSynchronized(method.getModifiers()), "unverified dispatch");
        initialize(owner);
        var call = new Call(key(method), List.copyOf(arguments));
        if (summaries.containsKey(call)) return summaries.get(call);
        check(active.size() < 16 && summaries.size() < 96 && active.add(call), "call graph bound");
        var declaration = declaration(method, MethodDeclaration.class);
        check(declaration.getBody() != null && declaration.parameters().size() == arguments.size(), "missing body");
        var scope = new Scope(method.isConstructor() ? owner : null, Modifier.isStatic(method.getModifiers()) ? null : owner);
        for (int i = 0; i < arguments.size(); i++) {
            var parameter = (SingleVariableDeclaration)declaration.parameters().get(i);
            scope.locals.put(key(parameter.resolveBinding()), arguments.get(i));
        }
        if (method.isConstructor()) {
            if (observer != null) observer.fields(owner);
            var type = declaration(owner, TypeDeclaration.class);
            check(Modifier.isFinal(owner.getModifiers()) && plainClass(owner), "unverified product type");
            for (Object member : type.bodyDeclarations()) {
                if (member instanceof Initializer init) check(Modifier.isStatic(init.getModifiers()), "instance initializer");
                if (member instanceof FieldDeclaration field && !Modifier.isStatic(field.getModifiers())) {
                    for (Object item : field.fragments()) check(((VariableDeclarationFragment)item).getInitializer() == null, "instance field initializer");
                }
            }
        }
        scope.statement(declaration.getBody());
        Value result = method.isConstructor() ? Value.PRODUCT : scope.result == null ? Value.VOID : scope.result;
        summaries.put(call, result);
        active.remove(call);
        return result;
    }

    static boolean plainClass(ITypeBinding owner) {
        return owner.isClass() && (!owner.isNested() || Modifier.isStatic(owner.getModifiers()))
                && owner.getSuperclass() != null && owner.getSuperclass().getQualifiedName().equals("java.lang.Object")
                && owner.getInterfaces().length == 0;
    }

    private void initialize(ITypeBinding owner) {
        if (observer != null && !prefix) observer.initialization.requireSafeInitialization(owner);
        if (!initialized.add(key(owner))) return;
        check(initialized.size() < 64 && plainClass(owner), "unverified class initializer");
        var type = declaration(owner, TypeDeclaration.class);
        var scope = new Scope(null, null);
        for (Object member : type.bodyDeclarations()) {
            if (member instanceof Initializer init && Modifier.isStatic(init.getModifiers())) scope.statement(init.getBody());
            if (member instanceof FieldDeclaration field && Modifier.isStatic(field.getModifiers())) {
                for (Object item : field.fragments()) {
                    var var = (VariableDeclarationFragment)item;
                    if (var.getInitializer() != null) scope.expression(var.getInitializer());
                }
            }
        }
    }

    private <T> T declaration(IBinding binding, Class<T> type) {
        site.work.charge(1);
        site.definitions.add(key(binding));
        var definition = site.definition(binding);
        check(definition != null && type.isInstance(definition.declaration()), "source unavailable");
        return type.cast(definition.declaration());
    }

    /** A constant read can skip class initialization only while its complete source expression stays constant. */
    private boolean primitiveConstant(Name use, IVariableBinding field, int depth) {
        check(field.isField() && field.getType().isPrimitive() && Modifier.isStatic(field.getModifiers())
                && Modifier.isFinal(field.getModifiers()) && field.getDeclaringClass().isFromSource(), "unbound primitive field");
        check(site.directOwner(use, use instanceof QualifiedName q ? q.getQualifier() : null, field.getDeclaringClass(), site.normalized), "indirect primitive field lookup");
        String id = key(field);
        Object value = field.getConstantValue();
        var cached = primitiveFields.get(id);
        if (cached != null) {
            check(Objects.equals(cached.orElse(null), value), "inconsistent primitive field");
            return cached.isPresent();
        }
        check(depth < 16 && primitiveFields.size() < 128, "primitive constant bound");
        var fragment = declaration(field, VariableDeclarationFragment.class);
        var current = fragment.resolveBinding();
        check(current != null && id.equals(key(current)) && current.getType().isEqualTo(field.getType())
                && Modifier.isStatic(current.getModifiers()) && Modifier.isFinal(current.getModifiers())
                && Objects.equals(current.getConstantValue(), value), "changed primitive field");
        if (value != null) {
            var initializer = fragment.getInitializer();
            if (initializer == null) throw unsupported("missing constant initializer");
            initializer.accept(new ASTVisitor() {
                int nesting;
                @Override public void preVisit(ASTNode node) { site.work.charge(1); check(++nesting <= 64, "constant syntax depth"); }
                @Override public void postVisit(ASTNode node) { nesting--; }
                @Override public boolean visit(SimpleName name) {
                    if (name.resolveBinding() instanceof IVariableBinding dependency) {
                        Name reference = name.getParent() instanceof QualifiedName q && q.getName() == name ? q : name;
                        check(primitiveConstant(reference, dependency, depth + 1), "nonconstant initializer reference");
                    }
                    return true;
                }
            });
        }
        primitiveFields.put(id, Optional.ofNullable(value));
        return value != null;
    }

    private final class Scope {
        final Map<String,Value> locals = new HashMap<>();
        final ITypeBinding constructor;
        Value result;
        int depth;
        final ITypeBinding receiver;
        Scope(ITypeBinding constructor, ITypeBinding receiver) { this.constructor = constructor; this.receiver = receiver; }

        void statement(Statement statement) {
            enter();
            try { checkStatement(statement); }
            finally { depth--; }
        }
        private void enter() {
            site.work.charge(1);
            check(++depth <= 64, "syntax depth");
        }
        private void checkStatement(Statement statement) {
            if (statement instanceof Block block) {
                for (Object item : block.statements()) statement((Statement)item);
            } else if (statement instanceof VariableDeclarationStatement vars) {
                declare(vars.fragments());
            } else if (statement instanceof ReturnStatement ret) {
                Value next = ret.getExpression() == null ? Value.VOID : expression(ret.getExpression());
                check(result == null || next == result, "incompatible exits");
                result = next;
            } else if (statement instanceof IfStatement choice) {
                primitive(choice.getExpression());
                statement(choice.getThenStatement());
                if (choice.getElseStatement() != null) statement(choice.getElseStatement());
            } else if (statement instanceof ForStatement loop) {
                if (observer != null) observer.finite(loop);
                for (Object init : loop.initializers()) expression((Expression)init);
                primitive(loop.getExpression());
                statement(loop.getBody());
                for (Object update : loop.updaters()) expression((Expression)update);
            } else if (statement instanceof ExpressionStatement expr) {
                expression(expr.getExpression());
            } else if (statement instanceof ThrowStatement thrown) {
                var error = requireType(thrown.getExpression(), ClassInstanceCreation.class);
                check(error.getAnonymousClassDeclaration() == null && (!site.normalized || JavaSourceTypeNames.closedType(error.getType(), site.work::charge))
                        && error.resolveTypeBinding() != null
                        && !error.resolveTypeBinding().isFromSource() && (error.resolveTypeBinding().getQualifiedName().equals("java.lang.IllegalArgumentException")
                            || observer != null && error.resolveTypeBinding().getQualifiedName().equals("java.lang.IllegalStateException"))
                        && (error.arguments().isEmpty() || error.arguments().size() == 1 && error.arguments().getFirst() instanceof StringLiteral), "unverified throw");
            } else throw unsupported("statement " + statement.getClass().getSimpleName());
        }

        void declare(List<?> fragments) {
            for (Object item : fragments) {
                var var = (VariableDeclarationFragment)item;
                locals.put(key(var.resolveBinding()), expression(var.getInitializer()));
            }
        }
        void primitive(Expression expr) { check(expression(expr) == Value.PRIMITIVE, "primitive operand"); }

        Value expression(Expression original) {
            enter();
            try { return checkExpression(unwrap(original)); }
            finally { depth--; }
        }
        private Value checkExpression(Expression e) {
            if (e instanceof NumberLiteral || e instanceof BooleanLiteral || e instanceof CharacterLiteral) return Value.PRIMITIVE;
            if (e instanceof StringLiteral) return Value.STRING;
            if (e instanceof NullLiteral) return Value.NIL;
            if (e instanceof QualifiedName n && n.getName().getIdentifier().equals("length")
                    && n.getQualifier().resolveTypeBinding() != null && n.getQualifier().resolveTypeBinding().isArray()) {
                array(n.getQualifier());
                return Value.PRIMITIVE;
            }
            if (observer != null && e instanceof ThisExpression self && self.getQualifier() == null && receiver != null)
                return Value.BORROWED_PRODUCT;
            if (observer != null && e instanceof FieldAccess f) return productField(f.resolveFieldBinding(), f.getExpression());
            if (e instanceof Name name) return read(name);
            if (e instanceof ArrayAccess access) {
                array(access.getArray()); primitive(access.getIndex()); return Value.PRIMITIVE;
            }
            if (e instanceof ArrayCreation creation) {
                check(primitiveArray(creation.resolveTypeBinding()), "array component");
                for (Object size : creation.dimensions()) primitive((Expression)size);
                if (creation.getInitializer() != null) expression(creation.getInitializer());
                return Value.OWNED_ARRAY;
            }
            if (e instanceof ArrayInitializer init) {
                for (Object element : init.expressions()) primitive((Expression)element);
                return Value.OWNED_ARRAY;
            }
            if (e instanceof MethodInvocation call) return call(call);
            if (e instanceof ClassInstanceCreation creation) {
                check(creation.getExpression() == null && creation.getAnonymousClassDeclaration() == null
                        && (!site.normalized || JavaSourceTypeNames.closedType(creation.getType(), site.work::charge)), "constructor dispatch");
                var args = arguments(creation.arguments());
                if (big(creation.resolveTypeBinding())) {
                    var init = creation.resolveConstructorBinding();
                    boolean fromMagnitude = prefix && args.equals(List.of(Value.PRIMITIVE, Value.OWNED_ARRAY)) && init != null
                            && !init.isRecovered() && big(init.getDeclaringClass()) && init.getParameterTypes().length == 2
                            && init.getParameterTypes()[0].getQualifiedName().equals("int")
                            && init.getParameterTypes()[1].getQualifiedName().equals("byte[]");
                    check(fromMagnitude || args.equals(List.of(Value.STRING, Value.PRIMITIVE)) || args.equals(List.of(Value.STRING)), "integer constructor");
                    return Value.BIG;
                }
                if (observer != null) observer.target(creation.resolveConstructorBinding());
                else if (site.normalized) site.checkSourceMethod(creation.resolveConstructorBinding());
                return invoke(creation.resolveConstructorBinding(), args);
            }
            if (e instanceof InfixExpression binary) {
                var operands = new ArrayList<Value>();
                operands.add(expression(binary.getLeftOperand())); operands.add(expression(binary.getRightOperand()));
                for (Object operand : binary.extendedOperands()) operands.add(expression((Expression)operand));
                if (operands.stream().allMatch(v -> v == Value.PRIMITIVE)) return Value.PRIMITIVE;
                if (operands.stream().allMatch(v -> v == Value.STRING) && binary.resolveConstantExpressionValue() instanceof String) return Value.STRING;
                check(operands.size() == 2 && operands.contains(Value.NIL) && (binary.getOperator() == InfixExpression.Operator.EQUALS
                        || binary.getOperator() == InfixExpression.Operator.NOT_EQUALS), "reference observation");
                return Value.PRIMITIVE;
            }
            if (e instanceof CastExpression cast) {
                check(cast.getType().isPrimitiveType(), "reference cast"); primitive(cast.getExpression()); return Value.PRIMITIVE;
            }
            if (e instanceof ConditionalExpression conditional) {
                primitive(conditional.getExpression());
                Value yes = expression(conditional.getThenExpression());
                check(yes == expression(conditional.getElseExpression()), "conditional ownership"); return yes;
            }
            if (e instanceof PrefixExpression prefix) {
                primitive(prefix.getOperand());
                if (prefix.getOperator() == PrefixExpression.Operator.INCREMENT || prefix.getOperator() == PrefixExpression.Operator.DECREMENT)
                    write(prefix.getOperand(), Value.PRIMITIVE);
                return Value.PRIMITIVE;
            }
            if (e instanceof PostfixExpression post) {
                primitive(post.getOperand()); return write(post.getOperand(), Value.PRIMITIVE);
            }
            if (e instanceof Assignment assignment) {
                Value value = expression(assignment.getRightHandSide());
                check(assignment.getOperator() == Assignment.Operator.ASSIGN || value == Value.PRIMITIVE, "reference update");
                return write(assignment.getLeftHandSide(), value);
            }
            if (e instanceof VariableDeclarationExpression vars) { declare(vars.fragments()); return Value.VOID; }
            throw unsupported("expression " + (e == null ? "null" : e.getClass().getSimpleName()));
        }

        private Value productField(IVariableBinding field, Expression base) {
            check(field != null && !field.isRecovered() && !Modifier.isStatic(field.getModifiers()), "unbound instance field");
            var owner = field.getDeclaringClass();
            if (base == null) check(receiver != null && owner.isEqualTo(receiver), "implicit field receiver");
            else {
                var value = expression(base);
                check((value == Value.PRODUCT || value == Value.BORROWED_PRODUCT) && owner.isEqualTo(base.resolveTypeBinding()), "unproven field receiver");
            }
            check(observer.fields(owner).stream().anyMatch(member -> key(member).equals(key(field))
                    && member.getModifiers() == field.getModifiers()), "field not in verified representation");
            return field.getType().isPrimitive() ? Value.PRIMITIVE : Value.READ_ARRAY;
        }

        private Value read(Name name) {
            if (observer != null && name.resolveBinding() instanceof IVariableBinding field && field.isField()
                    && !Modifier.isStatic(field.getModifiers())) {
                return productField(field, name instanceof QualifiedName q ? q.getQualifier() : null);
            }
            var binding = site.checkedVariable(name);
            var value = locals.get(key(binding));
            if (value != null) return value;
            check(binding.isField() && Modifier.isStatic(binding.getModifiers()) && Modifier.isFinal(binding.getModifiers()), "nonlocal mutable read");
            if (binding.getType().isPrimitive() && primitiveConstant(name, binding, 0)) return Value.PRIMITIVE;
            if (big(binding.getDeclaringClass())) {
                if (observer != null) {
                    var owner = binding.getDeclaringClass();
                    // A static member accessed via an expression evaluates that expression first.
                    boolean direct = JavaSourceTypeNames.directFieldRead(name, binding, site.work::charge)
                            || name instanceof QualifiedName q && q.getQualifier().getFullyQualifiedName().equals(owner.getQualifiedName())
                                && owner.isEqualTo(q.getQualifier().resolveBinding());
                    check(direct, "effectful integer constant qualifier");
                }
                site.constant(binding, 0);
                return Value.BIG;
            }
            initialize(binding.getDeclaringClass());
            if (binding.getType().isPrimitive()) return Value.PRIMITIVE;
            if (big(binding.getType())) {
                site.constant(binding, 0);
                // A source alias can still be null during reentrant class initialization. A successful
                // intrinsic call on it proves that call's result, but the alias alone is insufficient.
                return prefix ? Value.BIG_OR_NULL : Value.BIG;
            }
            check(primitiveArray(binding.getType()) && Modifier.isPrivate(binding.getModifiers()), "unverified array field");
            if (arrays != null) {
                check(site.directOwner(name, name instanceof QualifiedName q ? q.getQualifier() : null, binding.getDeclaringClass(), true),
                        "indirect static array lookup");
                arrays.prove(binding);
            }
            return Value.READ_ARRAY;
        }
        private void array(Expression expression) {
            Value kind = expression(expression);
            check(kind == Value.OWNED_ARRAY || kind == Value.READ_ARRAY, "array operand");
        }
        private Value write(Expression target, Value value) {
            if (target instanceof SimpleName name) {
                var previous = locals.get(key(name.resolveBinding()));
                check(previous == value || previous == Value.BIG_OR_NULL && value == Value.BIG, "nonlocal write or ownership change");
            } else if (target instanceof ArrayAccess access) {
                check(expression(access.getArray()) == Value.OWNED_ARRAY && value == Value.PRIMITIVE, "write to shared storage");
                primitive(access.getIndex());
            } else if (target instanceof FieldAccess field && constructor != null && field.getExpression() instanceof ThisExpression self
                    && self.getQualifier() == null) {
                var binding = field.resolveFieldBinding();
                check(binding != null && !Modifier.isStatic(binding.getModifiers()) && Modifier.isFinal(binding.getModifiers())
                        && constructor.isEqualTo(binding.getDeclaringClass()) && (value == Value.OWNED_ARRAY || value == Value.PRIMITIVE),
                        "product initialization");
            } else throw unsupported("nonlocal write");
            return value;
        }
        private List<Value> arguments(List<?> arguments) {
            var result = new ArrayList<Value>();
            for (Object arg : arguments) result.add(expression((Expression)arg));
            return result;
        }
        private Value call(MethodInvocation call) {
            var method = call.resolveMethodBinding();
            check(method != null && !method.isRecovered(), "unresolved call");
            if (Modifier.isStatic(method.getModifiers())) {
                check(observer == null ? site.checkedStaticCall(call) : observer.staticCallBound(call), "effectful qualifier for " + method.getDeclaringClass().getQualifiedName() + "." + method.getName());
                var args = arguments(call.arguments());
                if (method.getDeclaringClass().isFromSource()) return invoke(method, args);
                String name = method.getDeclaringClass().getQualifiedName() + "." + method.getName();
                if (jdk(call, "valueOf", "long") && args.equals(List.of(Value.PRIMITIVE))) return Value.BIG;
                if (name.equals("java.lang.System.arraycopy") && args.size() == 5 && args.get(2) == Value.OWNED_ARRAY
                        && (args.get(0) == Value.OWNED_ARRAY || args.get(0) == Value.READ_ARRAY)
                        && args.get(1) == Value.PRIMITIVE && args.get(3) == Value.PRIMITIVE && args.get(4) == Value.PRIMITIVE) return Value.VOID;
                if (name.equals("java.util.Arrays.fill") && args.equals(List.of(Value.OWNED_ARRAY, Value.PRIMITIVE))
                        && primitiveArray(method.getParameterTypes()[0])) return Value.VOID;
            } else {
                if (observer != null && method.getDeclaringClass().isFromSource()) {
                    var r = call.getExpression() == null && receiver != null ? Value.BORROWED_PRODUCT : expression(call.getExpression());
                    check(r == Value.PRODUCT || r == Value.BORROWED_PRODUCT, "unstable invocation receiver");
                    var staticType = call.getExpression() == null ? receiver : call.getExpression().resolveTypeBinding();
                    check(method.getDeclaringClass().isEqualTo(staticType), "receiver type");
                    return invoke(method, arguments(call.arguments()));
                }
                check(integerValue(expression(call.getExpression())), "unverified receiver");
                var args = arguments(call.arguments());
                if (jdk(call, "toByteArray")) return Value.OWNED_ARRAY;
                if (jdk(call, "mod", BIG) && args.size() == 1 && integerValue(args.getFirst())
                        || jdk(call, "shiftLeft", "int") && args.equals(List.of(Value.PRIMITIVE))
                        || jdk(call, "shiftRight", "int") && args.equals(List.of(Value.PRIMITIVE))) return Value.BIG;
                if (jdk(call, "intValue") || jdk(call, "longValue") || jdk(call, "longValueExact") || jdk(call, "intValueExact")
                        || jdk(call, "signum") || jdk(call, "bitLength")) return Value.PRIMITIVE;
            }
            throw unsupported("call " + method.getName());
        }
    }
    private static boolean integerValue(Value value) { return value == Value.BIG || value == Value.BIG_OR_NULL; }

    static boolean primitiveArray(ITypeBinding type) {
        return type != null && type.isArray() && type.getComponentType().isPrimitive();
    }
    private static void check(boolean condition, String reason) { if (!condition) throw unsupported(reason); }
    private static IllegalArgumentException unsupported(String reason) { return new IllegalArgumentException("Unproved factory effect: " + reason); }
}
