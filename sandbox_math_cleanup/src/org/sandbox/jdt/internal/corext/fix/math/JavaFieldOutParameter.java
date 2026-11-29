/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaGuardedFieldSource.*;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.jdt.core.dom.*;

/** Tracks a scalar result exported together with an independent boolean through a fresh local array.
 * These are reaching-use facts only. Field arithmetic, exceptions and sign invariance need separate proofs. */
final class JavaFieldOutParameter {
    record Observer(MethodDeclaration caller, MethodInvocation producer, VariableDeclarationFragment buffer,
            IfStatement branch, ArrayAccess onTrue, ArrayAccess onFalse, IVariableBinding value,
            IfStatement normalization, MethodInvocation target, MethodInvocation sign, MethodInvocation opposite) {}

    private JavaFieldOutParameter() {}

    static List<Observer> observers(JavaFieldCallSite inner, JavaValueSourceSummary.Work work) {
        MethodDeclaration wrapper = inner.caller();
        if (!Modifier.isStatic(wrapper.getModifiers()) || wrapper.resolveBinding() == null
                || !"boolean".equals(wrapper.resolveBinding().getReturnType().getQualifiedName())
                || !(inner.statement() instanceof ExpressionStatement operation)
                || !(operation.getExpression() instanceof Assignment store) || store.getOperator() != Assignment.Operator.ASSIGN
                || store.getRightHandSide() != inner.call() || !(store.getLeftHandSide() instanceof ArrayAccess output)
                || !(output.getArray() instanceof SimpleName slot) || !zero(output.getIndex())) return List.of();
        List<?> statements = wrapper.getBody().statements();
        if (statements.size() < 2 || statements.get(statements.size() - 2) != operation
                || !(statements.getLast() instanceof ReturnStatement ret) || !(ret.getExpression() instanceof SimpleName branch)
                || !JavaFieldCallSite.local(branch) || !"boolean".equals(branch.resolveTypeBinding().getQualifiedName())) return List.of();
        if (!(slot.resolveBinding() instanceof IVariableBinding parameter) || !parameter.isParameter()
                || !uses(wrapper, parameter, work).equals(List.of(slot))) return List.of();
        int argument = -1;
        for (int i = 0; i < wrapper.parameters().size(); i++) {
            if (parameter.isEqualTo(((SingleVariableDeclaration)wrapper.parameters().get(i)).resolveBinding())) argument = i;
        }
        if (argument < 0) return List.of();
        var result = new ArrayList<Observer>();
        for (var method : ((TypeDeclaration)wrapper.getParent()).getMethods()) {
            work.charge(1);
            if (method == wrapper || method.getBody() == null) continue;
            List<?> body = method.getBody().statements();
            for (int i = 1; i < body.size(); i++) {
                work.charge(1);
                var flag = declaration(body.get(i));
                if (flag == null || !(flag.getInitializer() instanceof MethodInvocation call)
                        || !wrapper.resolveBinding().isEqualTo(call.resolveMethodBinding())) continue;
                Observer observer = inspect(method, body, i, call, flag, argument, work);
                if (observer != null) result.add(observer);
            }
        }
        return List.copyOf(result);
    }

    private static Observer inspect(MethodDeclaration method, List<?> body, int at, MethodInvocation producer,
            VariableDeclarationFragment flag, int argument, JavaValueSourceSummary.Work work) {
        var buffer = declaration(body.get(at - 1));
        if (buffer == null || !(buffer.getInitializer() instanceof ArrayCreation creation) || creation.getInitializer() != null
                || creation.dimensions().size() != 1 || !Integer.valueOf(1).equals(((Expression)creation.dimensions().getFirst()).resolveConstantExpressionValue())
                || !(producer.arguments().get(argument) instanceof SimpleName arg) || !buffer.resolveBinding().isEqualTo(arg.resolveBinding())
                || !staticCall(producer) || !buffer.resolveBinding().getType().isEqualTo(producer.resolveMethodBinding().getParameterTypes()[argument])) return null;
        List<SimpleName> names = uses(method, buffer.resolveBinding(), work);
        if (names.size() != 3 || names.getFirst() != arg) return null;
        if (!(names.get(1).getParent() instanceof ArrayAccess onTrue) || !(names.get(2).getParent() instanceof ArrayAccess onFalse)
                || onTrue.getArray() != names.get(1) || onFalse.getArray() != names.get(2)
                || !zero(onTrue.getIndex()) || !zero(onFalse.getIndex())) return null;
        int next = at + 1;
        while (next < body.size()) {
            var var = declaration(body.get(next));
            if (var == null || var.getInitializer() != null) break;
            next++;
        }
        if (next + 1 >= body.size() || !(body.get(next) instanceof IfStatement branch)
                || !(branch.getExpression() instanceof SimpleName choice) || !flag.resolveBinding().isEqualTo(choice.resolveBinding())
                || !(branch.getThenStatement() instanceof Block yes) || !(branch.getElseStatement() instanceof Block no)) return null;
        IVariableBinding value = assigned(yes, onTrue);
        if (value == null || !value.isEqualTo(assigned(no, onFalse))
                || !(body.get(next + 1) instanceof IfStatement normal) || normal.getElseStatement() != null
                || !(normal.getExpression() instanceof InfixExpression test) || test.getOperator() != InfixExpression.Operator.NOT_EQUALS
                || test.hasExtendedOperands() || !(test.getLeftOperand() instanceof MethodInvocation target)
                || !(test.getRightOperand() instanceof MethodInvocation sign) || !noArgsReceiver(sign, value)
                || !target.arguments().isEmpty() || !sign.resolveMethodBinding().isEqualTo(target.resolveMethodBinding())
                || !(normal.getThenStatement() instanceof Block flip) || flip.statements().size() != 1
                || !(flip.statements().getFirst() instanceof ExpressionStatement statement)
                || !(statement.getExpression() instanceof Assignment replacement)
                || replacement.getOperator() != Assignment.Operator.ASSIGN || !(replacement.getLeftHandSide() instanceof SimpleName name)
                || !value.isEqualTo(name.resolveBinding()) || !(replacement.getRightHandSide() instanceof MethodInvocation opposite)
                || !noArgsReceiver(opposite, value) || !value.getType().isEqualTo(opposite.resolveTypeBinding())) return null;
        return new Observer(method, producer, buffer, branch, onTrue, onFalse, value, normal, target, sign, opposite);
    }

    private static IVariableBinding assigned(Block block, ArrayAccess read) {
        if (block.statements().isEmpty() || !(block.statements().getLast() instanceof ExpressionStatement statement)
                || !(statement.getExpression() instanceof Assignment assignment) || assignment.getOperator() != Assignment.Operator.ASSIGN
                || !(assignment.getLeftHandSide() instanceof SimpleName name) || !JavaFieldCallSite.local(name)) return null;
        ASTNode path = read;
        while (path.getParent() instanceof MethodInvocation call && (call.getExpression() == path || call.arguments().contains(path))) path = call;
        return path == assignment.getRightHandSide() ? (IVariableBinding)name.resolveBinding() : null;
    }

    private static boolean noArgsReceiver(MethodInvocation call, IVariableBinding value) {
        return call.resolveMethodBinding() != null && !call.resolveMethodBinding().isRecovered()
                && !Modifier.isStatic(call.resolveMethodBinding().getModifiers()) && call.arguments().isEmpty()
                && call.getExpression() instanceof SimpleName name && value.isEqualTo(name.resolveBinding());
    }

    private static VariableDeclarationFragment declaration(Object item) {
        return item instanceof VariableDeclarationStatement s && s.fragments().size() == 1
                ? (VariableDeclarationFragment)s.fragments().getFirst() : null;
    }

    private static boolean zero(Expression index) { return Integer.valueOf(0).equals(index.resolveConstantExpressionValue()); }

    private static List<SimpleName> uses(MethodDeclaration method, IVariableBinding binding, JavaValueSourceSummary.Work work) {
        List<SimpleName> names = new ArrayList<>();
        method.getBody().accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(SimpleName name) {
                if (!name.isDeclaration() && binding.isEqualTo(name.resolveBinding())) names.add(name);
                return true;
            }
        });
        return names;
    }
}
