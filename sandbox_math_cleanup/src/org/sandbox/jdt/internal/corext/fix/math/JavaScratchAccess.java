/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.eclipse.jdt.core.dom.*;
import de.regelsuche.math.algorithms.certificates.CertificateWork;
import de.regelsuche.math.algorithms.planning.ScratchReuse;

/** Recover definite writes and conservative reads without executing the inspected Java. */
final class JavaScratchAccess {
    private final IVariableBinding array;
    private final int size;
    private final CertificateWork work;
    private final List<ScratchReuse.Access> accesses = new ArrayList<>();
    private final Map<String, Integer> integers = new HashMap<>();

    private JavaScratchAccess(IVariableBinding array, int size, CertificateWork work) {
        this.array = array; this.size = size; this.work = work;
    }

    static ScratchReuse.Borrower inspect(MethodDeclaration method, IVariableBinding array, int size,
            CertificateWork work) {
        var scanner = new JavaScratchAccess(array, size, work);
        method.getBody().accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(SimpleName name) {
                if (!scanner.isArray(name)) return true;
                if (name.getParent() instanceof ArrayAccess access && access.getArray() == name) return true;
                throw unavailable();
            }
            @Override public boolean visit(LambdaExpression node) { throw unavailable(); }
            @Override public boolean visit(AnonymousClassDeclaration node) { throw unavailable(); }
            @Override public boolean visit(TypeDeclarationStatement node) { throw unavailable(); }
            @Override public boolean visit(TryStatement node) { throw unavailable(); }
            @Override public boolean visit(SynchronizedStatement node) { throw unavailable(); }
            @Override public boolean visit(ReturnStatement node) { throw unavailable(); }
            @Override public boolean visit(BreakStatement node) { throw unavailable(); }
            @Override public boolean visit(ContinueStatement node) { throw unavailable(); }
        });
        scanner.statement(method.getBody());
        return new ScratchReuse.Borrower(scanner.accesses);
    }

    private void statement(Statement statement) {
        work.charge(1);
        if (statement instanceof Block block) {
            for (Object child : block.statements()) statement((Statement) child);
        } else if (statement instanceof VariableDeclarationStatement declaration) {
            for (Object item : declaration.fragments()) {
                var variable = (VariableDeclarationFragment) item;
                expression(variable.getInitializer());
                Integer value = integer(variable.getInitializer());
                if (value != null) integers.put(key(variable.resolveBinding()), value);
                else integers.remove(key(variable.resolveBinding()));
            }
        } else if (statement instanceof ExpressionStatement expression) {
            expression(expression.getExpression());
        } else if (statement instanceof ForStatement loop && unroll(loop)) {
            // The complete bounded source loop has already been replayed.
        } else {
            // Unknown iteration counts and branches may read only, so one union covers every path.
            statement.accept(new ASTVisitor() {
                @Override public boolean visit(Assignment assignment) {
                    if (scratchTarget(assignment.getLeftHandSide())) throw unavailable();
                    return true;
                }
                @Override public boolean visit(PrefixExpression update) {
                    if (scratchTarget(update.getOperand())) throw unavailable();
                    return true;
                }
                @Override public boolean visit(PostfixExpression update) {
                    if (scratchTarget(update.getOperand())) throw unavailable();
                    return true;
                }
            });
            integers.clear();
            readOnly(statement);
        }
    }

    private boolean unroll(ForStatement loop) {
        if (loop.initializers().size() != 1 || loop.updaters().size() != 1
                || !(loop.initializers().get(0) instanceof VariableDeclarationExpression declaration)
                || declaration.fragments().size() != 1 || !(loop.getExpression() instanceof InfixExpression condition)
                || condition.hasExtendedOperands() || condition.getOperator() != InfixExpression.Operator.LESS)
            return false;
        var variable = (VariableDeclarationFragment) declaration.fragments().get(0);
        String identity = key(variable.resolveBinding());
        Integer start = integer(variable.getInitializer()), end = integer(condition.getRightOperand());
        if (!(condition.getLeftOperand() instanceof SimpleName name) || !identity.equals(binding(name))
                || start == null || end == null) return false;
        Integer step = step((Expression) loop.updaters().get(0), identity);
        if (step == null || step <= 0 || (long) end - start > 4096
                || start < end && (long) end - 1 + step > Integer.MAX_VALUE) return false;
        // These values were recovered from the current local bindings. The body
        // must not change any value that controls the exact iteration sequence.
        var controls = new HashSet<String>();
        controls.add(identity);
        var dependencies = new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(SimpleName name) {
                String variable = binding(name);
                if (variable != null) controls.add(variable);
                return true;
            }
        };
        condition.getRightOperand().accept(dependencies);
        ((Expression) loop.updaters().get(0)).accept(dependencies);
        loop.getBody().accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(Assignment assignment) {
                if (controls.contains(binding(assignment.getLeftHandSide()))) throw unavailable();
                return true;
            }
            @Override public boolean visit(PrefixExpression update) {
                if ((update.getOperator() == PrefixExpression.Operator.INCREMENT
                        || update.getOperator() == PrefixExpression.Operator.DECREMENT)
                        && controls.contains(binding(update.getOperand()))) throw unavailable();
                return true;
            }
            @Override public boolean visit(PostfixExpression update) {
                if (controls.contains(binding(update.getOperand()))) throw unavailable();
                return true;
            }
        });
        Integer previous = integers.get(identity);
        for (long value = start; value < end; value += step) {
            work.charge(1);
            integers.put(identity, (int) value);
            statement(loop.getBody());
        }
        if (previous == null) integers.remove(identity); else integers.put(identity, previous);
        return true;
    }

    private Integer step(Expression expression, String identity) {
        if (expression instanceof PrefixExpression prefix && prefix.getOperator() == PrefixExpression.Operator.INCREMENT
                && identity.equals(binding(prefix.getOperand()))) return 1;
        if (expression instanceof PostfixExpression postfix && postfix.getOperator() == PostfixExpression.Operator.INCREMENT
                && identity.equals(binding(postfix.getOperand()))) return 1;
        if (expression instanceof Assignment assignment && assignment.getOperator() == Assignment.Operator.PLUS_ASSIGN
                && identity.equals(binding(assignment.getLeftHandSide()))) return integer(assignment.getRightHandSide());
        return null;
    }

    private void expression(Expression expression) {
        if (expression == null) return;
        expression.accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) { work.charge(1); }
            @Override public boolean visit(Assignment assignment) {
                if (scratchTarget(assignment.getLeftHandSide())) {
                    for (ASTNode parent = assignment.getParent(); parent instanceof Expression; parent = parent.getParent())
                        if (parent instanceof ConditionalExpression || parent instanceof InfixExpression binary
                                && (binary.getOperator() == InfixExpression.Operator.CONDITIONAL_AND
                                    || binary.getOperator() == InfixExpression.Operator.CONDITIONAL_OR)) throw unavailable();
                    var target = (ArrayAccess) unwrap(assignment.getLeftHandSide());
                    expression(target.getIndex());
                    if (assignment.getOperator() != Assignment.Operator.ASSIGN) read(target);
                    expression(assignment.getRightHandSide());
                    Integer index = integer(target.getIndex());
                    if (index == null || index < 0 || index >= size) throw unavailable();
                    accesses.add(ScratchReuse.Access.write(index));
                } else {
                    expression(assignment.getLeftHandSide());
                    expression(assignment.getRightHandSide());
                    String target = binding(assignment.getLeftHandSide());
                    if (target != null) integers.remove(target);
                }
                return false;
            }
            @Override public boolean visit(ArrayAccess access) {
                if (isArray(access.getArray())) {
                    expression(access.getIndex());
                    read(access);
                    return false;
                }
                return true;
            }
            @Override public boolean visit(PostfixExpression update) {
                if (scratchTarget(update.getOperand())) throw unavailable();
                integers.remove(binding(update.getOperand()));
                return true;
            }
            @Override public boolean visit(PrefixExpression update) {
                if (update.getOperator() == PrefixExpression.Operator.INCREMENT
                        || update.getOperator() == PrefixExpression.Operator.DECREMENT) {
                    if (scratchTarget(update.getOperand())) throw unavailable();
                    integers.remove(binding(update.getOperand()));
                }
                return true;
            }
        });
        work.cells(accesses.size() * (long) (size + 1));
    }

    private void readOnly(ASTNode node) {
        node.accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode child) { work.charge(1); }
            @Override public boolean visit(ArrayAccess access) {
                if (isArray(access.getArray())) read(access);
                return true;
            }
        });
    }

    private void read(ArrayAccess access) {
        Integer index = integer(access.getIndex());
        if (index != null && index >= 0 && index < size) {
            accesses.add(ScratchReuse.Access.read(index));
            return;
        }
        Expression indexExpression = unwrap(access.getIndex());
        if (indexExpression instanceof InfixExpression mask && mask.getOperator() == InfixExpression.Operator.AND
                && !mask.hasExtendedOperands()) {
            Integer bound = integer(mask.getRightOperand());
            if (bound == null) bound = integer(mask.getLeftOperand());
            if (bound != null && bound >= 0 && bound < size) {
                work.charge(bound + 1L);
                accesses.add(new ScratchReuse.Access(false, IntStream.rangeClosed(0, bound).boxed().toList()));
                return;
            }
        }
        throw unavailable();
    }

    private Integer integer(Expression expression) {
        if (expression == null) return null;
        work.charge(1);
        if (expression.resolveConstantExpressionValue() instanceof Integer number) return number;
        if (expression instanceof ParenthesizedExpression parentheses) return integer(parentheses.getExpression());
        if (expression instanceof SimpleName name) return integers.get(binding(name));
        if (!(expression instanceof InfixExpression binary) || binary.hasExtendedOperands()) return null;
        Integer left = integer(binary.getLeftOperand()), right = integer(binary.getRightOperand());
        if (left == null || right == null) return null;
        var operator = binary.getOperator();
        if (operator == InfixExpression.Operator.PLUS) return left + right;
        if (operator == InfixExpression.Operator.MINUS) return left - right;
        if (operator == InfixExpression.Operator.LEFT_SHIFT) return left << right;
        if (operator == InfixExpression.Operator.RIGHT_SHIFT_SIGNED) return left >> right;
        if (operator == InfixExpression.Operator.RIGHT_SHIFT_UNSIGNED) return left >>> right;
        if (operator == InfixExpression.Operator.AND) return left & right;
        return null;
    }

    private boolean scratchTarget(Expression expression) {
        expression = unwrap(expression);
        return expression instanceof ArrayAccess access && isArray(access.getArray());
    }
    private boolean isArray(Expression expression) {
        return expression instanceof SimpleName name && name.resolveBinding() instanceof IVariableBinding variable
            && array.isEqualTo(variable);
    }
    private static String binding(Expression expression) {
        expression = unwrap(expression);
        return expression instanceof SimpleName name && name.resolveBinding() instanceof IVariableBinding variable ? key(variable) : null;
    }
    private static String key(IVariableBinding variable) {
        if (variable == null) throw unavailable();
        return variable.getVariableDeclaration().getKey();
    }
    private static Expression unwrap(Expression expression) {
        while (expression instanceof ParenthesizedExpression parentheses) expression = parentheses.getExpression();
        return expression;
    }
    static IllegalArgumentException unavailable() { return new IllegalArgumentException("SCRATCH_SOURCE_UNSUPPORTED"); } //$NON-NLS-1$
}
