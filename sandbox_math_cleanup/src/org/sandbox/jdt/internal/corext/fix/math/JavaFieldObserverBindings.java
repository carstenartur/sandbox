/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaGuardedFieldSource.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.eclipse.jdt.core.dom.*;

import de.regelsuche.math.algorithms.modular.QuadraticRootProgram;

/** Re-resolve the source-bound operations in the emitted observation guard, including cloned helper scopes. */
final class JavaFieldObserverBindings {
    private JavaFieldObserverBindings() {}

    static void verify(JavaFieldObservedProgram original, CompilationUnit generated, String generatedSource,
            QuadraticRootProgram program, JavaFieldGuardFacts facts) {
        var site = original.site;
        var caller = requireType(generated.findDeclaringNode(key(original.observer.caller().resolveBinding())), MethodDeclaration.class);
        var owner = requireType(caller.getParent(), TypeDeclaration.class);
        String prefix = original.prefix;
        var functions = new HashMap<String, MethodDeclaration>();
        for (var method : owner.getMethods()) {
            site.work.charge(1);
            String name = method.getName().getIdentifier();
            if (name.startsWith(prefix)) {
                require(Modifier.isStatic(method.getModifiers()) && Modifier.isPrivate(method.getModifiers())
                        && functions.put(name.substring(prefix.length()), method) == null);
            }
        }
        require(functions.keySet().equals(Set.of("Producer", "Coordinates", "LeftValue", "RightValue", "Left", "Right", "Finish")));
        var state = Arrays.stream(owner.getTypes()).filter(t -> t.getName().getIdentifier().equals(prefix + "State"))
                .findFirst().orElseThrow(JavaGuardedFieldSource::unavailable);
        var product = original.observer.value().getType();
        checkState(state, product);
        var constructor = key(state.resolveBinding());
        var callerCalls = copiedCalls(original.observer.caller(), site.source, site.work);
        var producerCalls = copiedCalls(original.scalar.caller(), site.source, site.work);
        var callerAdded = List.of("Producer", "Left", "Right", "Finish").stream()
                .map(name -> key(functions.get(name).resolveBinding())).toList();
        checkCopy(caller, generatedSource, callerCalls, callerAdded, original, false, constructor);
        if (!original.producerGuards.isEmpty()) {
            var trial = only(calls(caller, List.of(), site.work), functions.get("Producer").resolveBinding());
            var choice = requireType(trial.getParent(), ConditionalExpression.class);
            var fallback = requireType(choice.getElseExpression(), MethodInvocation.class);
            require(choice.getThenExpression() == trial && staticCall(fallback)
                    && same(bound(fallback), original.scalar.caller().resolveBinding())
                    && fallback.arguments().size() + 1 == trial.arguments().size());
            for (int i=0; i<fallback.arguments().size(); i++) {
                require(chargedText(generatedSource, arg(fallback,i), site.work)
                        .equals(chargedText(generatedSource, arg(trial,i), site.work)));
            }
            require(chargedText(generatedSource, choice.getExpression(), site.work).equals(String.join(" && ", original.producerGuards)));
            choice.getExpression().accept(new ASTVisitor() {
                @Override public void preVisit(ASTNode node) { site.work.charge(1); }
                @Override public boolean visit(TypeLiteral literal) { require(big(literal.getType().resolveBinding())); return true; }
                @Override public boolean visit(SimpleName name) {
                    if (name.resolveBinding() instanceof IVariableBinding v)
                        require(((List<?>)trial.arguments()).stream().anyMatch(a -> a instanceof SimpleName n && v.isEqualTo(n.resolveBinding())));
                    return true;
                }
            });
        }

        var producer = functions.get("Producer");
        checkCopy(producer, generatedSource, producerCalls, List.of(key(functions.get("Coordinates").resolveBinding())),
                original, true, constructor);
        var producerInvocations = calls(producer, List.of(), site.work);
        var fallback = only(producerInvocations, site.method.resolveBinding());
        var attempt = only(producerInvocations, functions.get("Coordinates").resolveBinding());
        verifyCoordinates(original, functions.get("Coordinates"), fallback, attempt, program, facts, generatedSource);

        checkValue(original.left, functions.get("LeftValue"), site.work);
        checkValue(original.right, functions.get("RightValue"), site.work);
        var rawFields = Arrays.stream(product.getDeclaredFields()).filter(f -> !Modifier.isStatic(f.getModifiers())).toList();
        require(rawFields.size() == 1);
        var raw = rawFields.getFirst();
        for (String op : List.of("Left", "Right", "Finish")) {
            var method = functions.get(op);
            boolean finish = op.equals("Finish");
            var compared = new java.util.HashSet<String>();
            int[] rawReads = {0};
            method.accept(new ASTVisitor() {
                @Override public void preVisit(ASTNode node) { site.work.charge(1); }
                @Override public boolean visit(CatchClause clause) {
                    require(jdkType(clause.getException().getType().resolveBinding(), "java.lang.RuntimeException"));
                    return true;
                }
                @Override public boolean visit(SimpleName name) {
                    if (name.resolveBinding() instanceof IVariableBinding v && v.isField()) {
                        if (key(v.getVariableDeclaration()).equals(key(raw))) {
                            require(finish && name.getParent() instanceof QualifiedName);
                            var access = (QualifiedName)name.getParent();
                            var receiver = requireType(access.getQualifier(), SimpleName.class);
                            var local = variable(receiver);
                            require(!local.isField() && !local.isParameter() && local.getType().isEqualTo(product)
                                    && method.resolveBinding().isEqualTo(local.getDeclaringMethod()) && compared.add(local.getName()));
                            ASTNode comparison = access.getParent();
                            require(raw.getType().isArray() ? comparison instanceof MethodInvocation
                                    : comparison instanceof InfixExpression eq && eq.getOperator() == InfixExpression.Operator.EQUALS);
                            rawReads[0]++;
                        }
                        else require(v.getDeclaringClass() != null && key(v.getDeclaringClass()).equals(constructor));
                    }
                    return true;
                }
                @Override public boolean visit(MethodInvocation call) {
                    var m = bound(call);
                    if (finish && same(m, original.observer.sign().resolveMethodBinding())) return true;
                    if (finish && same(m, original.observer.opposite().resolveMethodBinding())) return true;
                    if (finish && jdkType(m.getDeclaringClass(), "java.util.Arrays")) {
                        var params = m.getParameterTypes();
                        require(staticCall(call) && m.getName().equals("equals") && params.length == 2
                                && raw.getType().isArray() && params[0].isEqualTo(raw.getType()) && params[1].isEqualTo(raw.getType()));
                        return true;
                    }
                    if (jdkType(m.getDeclaringClass(), "java.util.function.Supplier")) {
                        require(m.getName().equals("get") && m.getParameterTypes().length == 0 && m.getReturnType().isEqualTo(product));
                        return true;
                    }
                    require(!finish && (same(m, site.method.resolveBinding()) || same(m, functions.get(op + "Value").resolveBinding()))
                            && staticCall(call));
                    return true;
                }
            });
            require(rawReads[0] == (finish ? 2 : 0) && (!finish || compared.equals(Set.of("a", "b"))));
        }
    }

    private static void checkState(TypeDeclaration holder, ITypeBinding product) {
        var state = holder.resolveBinding();
        if (state == null) throw unavailable();
        require(!state.isRecovered() && Modifier.isFinal(state.getModifiers()) && Modifier.isStatic(state.getModifiers())
                && Modifier.isPrivate(state.getModifiers()) && jdkType(state.getSuperclass(), "java.lang.Object"));
        var fields = new HashMap<String,ITypeBinding>();
        for (var field : state.getDeclaredFields()) if (!Modifier.isStatic(field.getModifiers())) fields.put(field.getName(), field.getType());
        require(fields.keySet().equals(Set.of("roots", "inputs", "other", "alternateY", "exactY")));
        var roots = fields.get("roots");
        var inputs = fields.get("inputs");
        var supplier = fields.get("exactY");
        require(roots.isArray() && roots.getComponentType().isEqualTo(product) && inputs.isArray() && big(inputs.getComponentType())
                && fields.get("other").isEqualTo(product) && fields.get("alternateY").isEqualTo(product)
                && jdkType(supplier, "java.util.function.Supplier") && supplier.getTypeArguments().length == 1
                && supplier.getTypeArguments()[0].isEqualTo(product));
    }

    private static void checkValue(JavaFieldReceiverPath path, MethodDeclaration emitted, JavaValueSourceSummary.Work work) {
        // The independent operands moved to actual arguments. Compare only the residual receiver chain.
        var expected = calls(path.source(), path.common(), work).stream().map(c -> key(bound(c).getMethodDeclaration())).toList();
        var actual = calls(emitted, List.of(), work).stream().map(c -> key(bound(c).getMethodDeclaration())).toList();
        require(!expected.isEmpty() && expected.equals(actual));
    }

    private static List<MethodInvocation> calls(ASTNode scope, List<Expression> skip, JavaValueSourceSummary.Work work) {
        var found = new ArrayList<MethodInvocation>();
        scope.accept(new ASTVisitor() {
            @Override public boolean preVisit2(ASTNode node) { work.charge(1); return !skip.contains(node); }
            @Override public boolean visit(MethodInvocation call) { found.add(call); return true; }
        });
        return found;
    }

    private static Map<String,String> copiedCalls(MethodDeclaration source, String text, JavaValueSourceSummary.Work work) {
        var methods = new HashMap<String,String>();
        for (var call : calls(source, List.of(), work)) {
            String id = key(bound(call).getMethodDeclaration());
            String previous = methods.put(chargedText(text, call, work), id);
            // A repeated spelling with distinct bindings cannot establish a unique copied call.
            require(previous == null || previous.equals(id));
        }
        return methods;
    }

    private static void checkCopy(MethodDeclaration copy, String source, Map<String,String> expected,
            List<String> added, JavaFieldObservedProgram original, boolean producer, String stateKey) {
        var site = original.site;
        for (var call : calls(copy, List.of(), site.work)) {
            var binding = bound(call);
            String id = key(binding.getMethodDeclaration());
            if (id.equals(expected.get(chargedText(source, call, site.work)))) continue;
            if (added.contains(id)) { require(staticCall(call)); continue; }
            if (!producer && !original.producerGuards.isEmpty()) {
                if (same(binding, original.scalar.caller().resolveBinding()) && staticCall(call)) continue;
                if (jdkType(binding.getDeclaringClass(), "java.lang.Object") && binding.getName().equals("getClass")
                        && Modifier.isFinal(binding.getModifiers()) && call.arguments().isEmpty()) continue;
            }
            require(producer && (same(binding, site.sink.resolveMethodBinding()) && staticCall(call)
                    || jdk(call, "negate") || jdk(call, "mod", BIG) && key(site.checkedVariable(arg(call, 0))).equals(site.modulusField.key())));
        }
        copy.accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { site.work.charge(1); }
            @Override public boolean visit(CatchClause clause) {
                if (clause.getException().getName().getIdentifier().equals(original.prefix + "Exception"))
                    require(jdkType(clause.getException().getType().resolveBinding(), "java.lang.RuntimeException"));
                return true;
            }
            @Override public boolean visit(ClassInstanceCreation creation) {
                if (creation.getType().toString().equals(original.prefix + "State")) {
                    var ctor = creation.resolveConstructorBinding();
                    require(ctor != null && !ctor.isRecovered() && ctor.getParameterTypes().length == 0
                            && ctor.isDefaultConstructor() && key(ctor.getDeclaringClass()).equals(stateKey));
                }
                return true;
            }
        });
    }

    private static void verifyCoordinates(JavaFieldObservedProgram original, MethodDeclaration helper, MethodInvocation fallback,
            MethodInvocation attempt, QuadraticRootProgram program, JavaFieldGuardFacts facts, String source) {
        var site = original.site;
        var returnType = helper.resolveBinding().getReturnType();
        require(returnType.isArray() && big(returnType.getComponentType()));
        int n = facts.witnessKey().isEmpty() ? 3 : 4;
        require(helper.parameters().size() == n && attempt.arguments().size() == n);
        var roles = new ArrayList<Ref>();
        for (int i = 0; i < 3; i++) {
            int index = original.scalar.call().arguments().indexOf(original.scalar.arguments().get(i));
            require(index >= 0 && variable(arg(attempt, i)).isEqualTo(variable(arg(fallback, index))));
            var formal = (SingleVariableDeclaration)helper.parameters().get(i);
            require(big(formal.resolveBinding().getType()) && formal.getName().getIdentifier().equals(site.inputs.get(i).spelling()));
            roles.add(new Ref(formal.getName().getIdentifier(), key(formal.resolveBinding()), null));
        }
        var body = helper.getBody().statements();
        require(body.size() == 3 && body.getLast() instanceof ReturnStatement ret && ret.getExpression() instanceof NullLiteral);
        var declaration = requireType(body.getFirst(), VariableDeclarationStatement.class);
        require(declaration.fragments().size() == 1);
        var modulus = (VariableDeclarationFragment)declaration.fragments().getFirst();
        require(big(modulus.resolveBinding().getType()) && modulus.getName().getIdentifier().equals(site.modulus.spelling())
                && key(site.checkedVariable(modulus.getInitializer())).equals(site.modulusField.key()));
        var fast = requireType(body.get(1), IfStatement.class);
        String witness = "";
        if (n == 4) {
            var actual = variable(arg(attempt, 3));
            var unit = (CompilationUnit)attempt.getRoot();
            ASTNode copy = unit.findDeclaringNode(actual);
            ASTNode declarationInSource = site.unit.findDeclaringNode(facts.witnessKey());
            require(copy != null && declarationInSource != null && chargedText(source, copy, site.work)
                    .equals(chargedText(site.source, declarationInSource, site.work)));
            var formal = (SingleVariableDeclaration)helper.parameters().get(3);
            require(formal.resolveBinding().getType().getName().equals("boolean"));
            witness = formal.getName().getIdentifier();
            fast.getExpression().accept(new ASTVisitor() {
                @Override public boolean visit(SimpleName name) {
                    if (name.getIdentifier().equals(formal.getName().getIdentifier())) require(formal.resolveBinding().isEqualTo(name.resolveBinding()));
                    return true;
                }
            });
        }
        var decoded = new JavaFieldProgramLowering(site, original.prefix, "        ", facts, witness, roles,
                key(modulus.resolveBinding())).decode(fast, true, source);
        require(decoded.equals(program));
    }

    private static String chargedText(String source, ASTNode node, JavaValueSourceSummary.Work work) {
        work.charge(1L + node.getLength());
        return JavaFieldCallSite.text(source, node);
    }

    private static MethodInvocation only(List<MethodInvocation> calls, IMethodBinding expected) {
        var found = calls.stream().filter(c -> same(bound(c), expected)).toList();
        require(found.size() == 1);
        return found.getFirst();
    }
    private static IMethodBinding bound(MethodInvocation call) {
        var binding = call.resolveMethodBinding();
        key(binding);
        return binding;
    }
    private static boolean same(IMethodBinding x, IMethodBinding y) {
        return key(x.getMethodDeclaration()).equals(key(y.getMethodDeclaration()));
    }
    private static boolean jdkType(ITypeBinding type, String name) {
        return type != null && !type.isRecovered() && !type.isFromSource() && name.equals(type.getErasure().getQualifiedName());
    }
}
