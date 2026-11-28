/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaGuardedFieldSource.*;
import static org.sandbox.jdt.internal.corext.fix.math.JavaFieldCallSite.text;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;
import org.eclipse.jdt.core.dom.*;
import de.regelsuche.math.algorithms.modular.QuadraticRootProgram;

/** Lowering of a source-bound two-representative guard. Shared operands and the target sign are evaluated once. */
final class JavaFieldObservedProgram {
    final JavaGuardedFieldSource site;
    final JavaFieldCallSite scalar;
    final JavaFieldOutParameter.Observer observer;
    final JavaFieldReceiverPath left, right;
    final String prefix, product, signType, sign, opposite;
    final List<String> fields, producerGuards;

    JavaFieldObservedProgram(JavaGuardedFieldSource site, JavaFieldCallSite scalar, JavaFieldOutParameter.Observer observer, String prefix) {
        this.site = site; this.scalar = scalar; this.observer = observer; this.prefix = prefix;
        var effects = new JavaFieldObserverEffects(site);
        var type = observer.value().getType();
        require(type.isTopLevel() && Modifier.isFinal(type.getModifiers()) && type.isEqualTo(site.sink.resolveTypeBinding())
                && type.getSuperclass() != null && "java.lang.Object".equals(type.getSuperclass().getQualifiedName())
                && type.getInterfaces().length == 0);
        var factory = effects.inspectFactory(site.sink.resolveMethodBinding());
        require(factory.kind() == JavaFieldObserverEffects.ResultKind.FRESH_PRODUCT);
        // Cold inputs may take any of the unchanged scalar's exits. A null return could produce a
        // helpful NPE mentioning the original buffer rather than the generated helper parameter.
        for (var ret : JavaFieldCallSite.returns(site.method, site.work))
            require(ret.getExpression() instanceof MethodInvocation f && site.sink.resolveMethodBinding().isEqualTo(f.resolveMethodBinding()));
        require(effects.inspect(observer.sign().resolveMethodBinding()).kind() == JavaFieldObserverEffects.ResultKind.PRIMITIVE);
        require(effects.inspect(observer.opposite().resolveMethodBinding()).kind() == JavaFieldObserverEffects.ResultKind.FRESH_PRODUCT);
        ITypeBinding signResult = observer.sign().resolveTypeBinding();
        require(signResult.isPrimitive() && List.of("boolean", "int", "byte", "short", "long", "char").contains(signResult.getName())
                && observer.target().getExpression() instanceof SimpleName name && JavaFieldCallSite.local(name)
                && !observer.value().isEqualTo(name.resolveBinding()));
        var target = variable(observer.target().getExpression());
        var declared = site.unit.findDeclaringNode(target);
        require(declared != null && declared.getStartPosition() < observer.buffer().getStartPosition()
                && (target.isEffectivelyFinal() || Modifier.isFinal(target.getModifiers())));
        product = type.getQualifiedName(); signType = signResult.getName();
        sign = observer.sign().getName().getIdentifier(); opposite = observer.opposite().getName().getIdentifier();
        left = JavaFieldReceiverPath.inspect(site, observer, observer.onTrue(), effects);
        right = JavaFieldReceiverPath.inspect(site, observer, observer.onFalse(), effects);
        // A downstream observer may inspect any bit, retain an identity, or publish the object. Only uses
        // through audited, identity-insensitive methods that erase this freshly allocated receiver are admitted.
        observer.caller().getBody().accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { site.work.charge(1); }
            @Override public boolean visit(SimpleName name) {
                if (!name.isDeclaration() && name.getStartPosition() >= end(observer.normalization())
                        && observer.value().isEqualTo(name.resolveBinding())) {
                    require(name.getParent() instanceof MethodInvocation m && m.getExpression() == name
                            && m.resolveMethodBinding() != null && !Modifier.isStatic(m.resolveMethodBinding().getModifiers()));
                    effects.inspect(((MethodInvocation)name.getParent()).resolveMethodBinding());
                }
                return true;
            }
        });
        require(JavaFieldCallSite.returns(scalar.caller(), site.work).size() == 1
                && !Modifier.isSynchronized(scalar.caller().getModifiers()) && scalar.caller().typeParameters().isEmpty()
                && scalar.caller().thrownExceptionTypes().isEmpty() && scalar.caller().resolveBinding() != null
                && !scalar.caller().resolveBinding().isVarargs() && !scalar.caller().resolveBinding().isGenericMethod());
        var members = new ArrayList<String>();
        for (var f : factory.fields()) {
            site.work.charge(1);
            if (Modifier.isStatic(f.getModifiers())) continue;
            require(Modifier.isFinal(f.getModifiers()) && !Modifier.isPrivate(f.getModifiers())
                    && (Modifier.isPublic(f.getModifiers()) || type.getPackage().isEqualTo(observer.caller().resolveBinding().getDeclaringClass().getPackage())));
            var fieldType = f.getType();
            if (fieldType.isPrimitive() && !List.of("double","float").contains(fieldType.getName()))
                members.add("a." + f.getName() + " == b." + f.getName());
            else {
                require(fieldType.isArray() && fieldType.getComponentType().isPrimitive()
                        && !List.of("float","double").contains(fieldType.getComponentType().getName()));
                members.add("java.util.Arrays.equals(a." + f.getName() + ", b." + f.getName() + ")");
            }
        }
        // Restrict to one representation array: an array-alias topology cannot be inferred from element equality.
        require(members.size() == 1);
        fields = List.copyOf(members);
        producerGuards = new JavaFieldProducerPrefix(site,effects,type).inspect(scalar,observer);
    }

    private record Edit(ASTNode node, String replacement) {}
    private static int end(ASTNode n) { return n.getStartPosition() + n.getLength(); }
    private String render(ASTNode scope, List<Edit> edits) {
        var output = new StringBuilder(text(site.source, scope));
        int start = scope.getStartPosition();
        for (var edit : edits.stream().sorted(Comparator.comparingInt((Edit e) -> e.node().getStartPosition()).reversed()).toList()) {
            output.replace(edit.node().getStartPosition() - start, end(edit.node()) - start, edit.replacement());
        }
        return output.toString();
    }

    record Lowered(String replacement, List<JavaSourceRewritePlan.Change> changes) {}
    String emit(QuadraticRootProgram program, JavaFieldGuardFacts facts) { return lower(program, facts).replacement(); }

    Lowered lower(QuadraticRootProgram program, JavaFieldGuardFacts facts) {
        require(!program.equal().normalizeRealCharacter() && !program.unequal().normalizeRealCharacter());
        String state = prefix + "State", local = observer.buffer().getName().getIdentifier();
        var call = observer.producer();
        var decl = requireType(observer.buffer().getParent(), VariableDeclarationStatement.class);
        var edits = List.of(
                new Edit(decl, state + " " + local + " = new " + state + "();"),
                new Edit(call, producerCall(call, local)),
                new Edit(left.source(), prefix + "Left(" + local + ", " + local + ".roots[0], " + left.arguments(site.source) + ")"),
                new Edit(right.source(), prefix + "Right(" + local + ", " + local + ".roots[0], " + right.arguments(site.source) + ")"),
                new Edit(observer.normalization(), observer.value().getName() + " = " + prefix + "Finish(" + local + ", " + observer.value().getName()
                        + ", " + text(site.source, observer.target()) + ");"));
        String type = site.bigName(), witness = facts.witnessKey().isEmpty() ? "" : prefix + "Norm";
        String parameters = String.join(", ", site.inputs.stream().map(r -> type + " " + r.spelling()).toList());
        String ordered = String.join(", ", scalar.arguments().stream().map(SimpleName::getIdentifier).toList());
        if (!witness.isEmpty()) { parameters += ", boolean " + witness; ordered += ", " + facts.witnessName(); }
        var emitter = new JavaFieldProgramLowering(site, prefix, "        ", facts, witness, site.inputs, site.modulus.key());
        String coords = "\n\n    private static " + type + "[] " + prefix + "Coordinates(" + parameters + ") {\n        "
                + type + " " + site.modulus.spelling() + " = " + site.modulusField.spelling() + ";\n        "
                + emitter.emitCoordinates(program) + "return null;\n    }";
        var original = requireType(scalar.statement(), ExpressionStatement.class);
        var slot = ((Assignment)original.getExpression()).getLeftHandSide();
        String dest = text(site.source, slot);
        List<?> rawArgs = scalar.call().arguments();
        String actualArgs = String.join(", ", rawArgs.stream().map(n -> text(site.source,(ASTNode)n)).toList());
        String name = prefix + "Pair", st = prefix + "StateArg", f = site.sink.getExpression() == null ? "" : text(site.source, site.sink.getExpression()) + ".";
        String factory = f + site.sink.getName().getIdentifier();
        String p = site.modulusField.spelling();
        String statement = type + "[] " + name + " = " + prefix + "Coordinates(" + ordered + ");\n"
                + "        if (" + name + " != null) {\n"
                + "            try {\n"
                + "                " + dest + " = " + factory + "(" + name + "[0], " + name + "[1]);\n"
                + "                " + st + ".other = " + factory + "(" + name + "[0].negate().mod(" + p + "), " + name + "[1].negate().mod(" + p + "));\n"
                + "            } catch (@java.lang.SuppressWarnings(\"unused\") java.lang.RuntimeException " + prefix + "Exception) {\n"
                + "                " + st + ".other = null;\n            }\n        }\n"
                + "        if (" + st + ".other == null) {\n            " + text(site.source, original) + "\n        } else {\n"
                + "            " + st + ".inputs = new " + type + "[] { " + actualArgs + " };\n        }";
        var wrapper = scalar.caller();
        var formals = new ArrayList<String>();
        for (Object p0 : wrapper.parameters()) formals.add(text(site.source,(ASTNode)p0));
        formals.add(state + " " + st);
        String producer = "\n\n    private static boolean " + prefix + "Producer(" + String.join(", ", formals) + ")\n    "
                + render(wrapper.getBody(), List.of(new Edit(original, statement)));
        String holder = "\n\n    private static final class " + state + " {\n        final " + product + "[] roots = new " + product + "[1];\n        " + type + "[] inputs;\n        " + product + " other, alternateY;\n"
                + "        java.util.function.Supplier<" + product + "> exactY;\n    }";
        String finish = "\n\n    private static " + product + " " + prefix + "Finish(" + state + " state, " + product + " value, " + signType + " target) {\n"
                + "        " + product + " result = value;\n        if (state.alternateY != null) {\n            try {\n"
                + "                " + product + " a = target != value." + sign + "() ? value." + opposite + "() : value;\n"
                + "                " + product + " b = state.alternateY;\n"
                + "                if (target != b." + sign + "()) b = b." + opposite + "();\n"
                + "                if (" + String.join(" && ", fields) + ") return a;\n"
                + "            } catch (@java.lang.SuppressWarnings(\"unused\") java.lang.RuntimeException " + prefix + "Exception) {\n                // Replay the exact source below.\n            }\n"
                + "            result = state.exactY.get();\n        }\n"
                + "        return target != result." + sign + "() ? result." + opposite + "() : result;\n    }";
        String members = holder + coords + producer + branch(left, state, "Left") + branch(right, state, "Right") + finish;
        var changes = new ArrayList<JavaSourceRewritePlan.Change>();
        for (var edit : edits) changes.add(new JavaSourceRewritePlan.Change(edit.node().getStartPosition(), edit.node().getLength(),
                MathematicalAnalysis.digest(text(site.source, edit.node())), edit.replacement()));
        changes.add(new JavaSourceRewritePlan.Change(end(observer.caller()), 0, MathematicalAnalysis.digest(""), members));
        return new Lowered(render(observer.caller(), edits) + members, List.copyOf(changes));
    }

    private String producerCall(MethodInvocation call, String local) {
        String specialized = invoke(call, prefix + "Producer", local, true);
        if (producerGuards.isEmpty()) return specialized;
        return "(" + String.join(" && ", producerGuards) + " ? " + specialized + " : "
                + invoke(call, call.getName().getIdentifier(), local, false) + ")";
    }

    private String invoke(MethodInvocation call, String name, String extra, boolean passState) {
        String owner = call.getExpression() == null ? "" : text(site.source, call.getExpression()) + ".";
        var args = new ArrayList<String>();
        for (Object arg : call.arguments()) {
            if (arg instanceof SimpleName n && observer.buffer().resolveBinding().isEqualTo(n.resolveBinding())) args.add(extra + ".roots");
            else args.add(text(site.source, (ASTNode)arg));
        }
        if (passState) args.add(extra);
        return owner + name + "(" + String.join(", ", args) + ")";
    }
    private String branch(JavaFieldReceiverPath path, String state, String suffix) {
        String name = prefix + suffix, function = name + "Value";
        String[] parameters = IntStream.range(0, path.common().size()).mapToObj(i -> "p" + i).toArray(String[]::new);
        String args = String.join(", ", parameters);
        String decl = String.join(", ", Arrays.stream(parameters).map(n -> product + " " + n).toList());
        String root = scalar.call().getName().getIdentifier() + "(state.inputs[0], state.inputs[1], state.inputs[2])";
        return "\n\n    private static " + product + " " + function + "(" + product + " value, " + decl + ") {\n        return " + path.expression() + ";\n    }"
                + "\n\n    private static " + product + " " + name + "(" + state + " state, " + product + " value, " + decl + ") {\n"
                + "        if (state.other == null) return " + function + "(value, " + args + ");\n"
                + "        state.exactY = () -> " + function + "(" + root + ", " + args + ");\n"
                + "        try {\n            " + product + " first = " + function + "(value, " + args + ");\n"
                + "            state.alternateY = " + function + "(state.other, " + args + ");\n            return first;\n"
                + "        } catch (@java.lang.SuppressWarnings(\"unused\") java.lang.RuntimeException " + prefix + "Exception) {\n            state.alternateY = null;\n"
                + "            return state.exactY.get();\n        }\n    }";
    }
}
