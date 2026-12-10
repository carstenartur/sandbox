/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import static org.sandbox.jdt.internal.corext.fix.math.JavaByteFieldContract.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import org.eclipse.jdt.core.dom.*;
import de.regelsuche.math.algorithms.iteration.BinaryFieldArithmetic;
import de.regelsuche.math.algorithms.iteration.IterationLimits;
import de.regelsuche.sdk.optimization.ComputationOptimizer;
import de.regelsuche.sdk.optimization.iteration.BinaryFieldSdk;
import de.regelsuche.sdk.optimization.iteration.TableXorReductionSdk;

/** Proves a computed scalar byte product using the existing typed Java task interpreter.
 * Consumer Java is never executed. Every byte pair is checked by the core polynomial oracle.
 */
final class JavaComputedByteField {
    record Proof(BinaryFieldArithmetic.Verified field, MethodDeclaration kernel) { }
    private JavaComputedByteField() { }

    static Proof prove(CompilationUnit request, IMethodBinding target,
            MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        var seen = new HashSet<String>();
        JavaSourceContext.Definition definition = null;
        MethodDeclaration method = null;
        while (true) {
            work.charge(1);
            require(plain(target, 2) && seen.add(target.getKey()) && seen.size() <= 4);
            definition = JavaSourceContext.definition(request, target);
            if (definition == null) throw JavaValueSourceSummary.unavailable("COMPUTED_FIELD_SOURCE"); //$NON-NLS-1$
            require(definition.declaration() instanceof MethodDeclaration);
            method = (MethodDeclaration) definition.declaration();
            require(same(target, method.resolveBinding()) && inert(method, work));
            if (method.getBody().statements().size() == 1 && method.getBody().statements().getFirst() instanceof ReturnStatement returned
                    && returned.getExpression() instanceof MethodInvocation delegate) {
                require(staticReceiver(delegate) && delegate.arguments().size() == 2);
                for (int i = 0; i < 2; i++) require(delegate.arguments().get(i) instanceof SimpleName name
                    && same(name.resolveBinding(), ((SingleVariableDeclaration) method.parameters().get(i)).resolveBinding()));
                target = delegate.resolveMethodBinding();
            } else break;
        }
        require(method.getBody() != null && !method.getBody().statements().isEmpty() && method.getBody().statements().size() <= 64);
        List<?> statements = method.getBody().statements();
        require(statements.getLast() instanceof ReturnStatement);
        var locals = new HashSet<String>();
        var normalized = new HashSet<String>();
        var parameters = new HashSet<String>();
        for (Object value : method.parameters()) parameters.add(((SingleVariableDeclaration) value).resolveBinding().getKey());
        for (Object value : statements) {
            work.charge(1);
            Statement statement = (Statement) value;
            if (statement instanceof VariableDeclarationStatement declaration) {
                require(primitive(declaration.getType().resolveBinding(), "int") && declaration.modifiers().isEmpty()); //$NON-NLS-1$
                for (Object entry : declaration.fragments()) {
                    var variable = (VariableDeclarationFragment) entry;
                    total(variable.getInitializer(), parameters, normalized, locals, work);
                    locals.add(variable.resolveBinding().getKey());
                }
            } else if (statement instanceof ExpressionStatement line && line.getExpression() instanceof Assignment assignment) {
                require(assignment.getLeftHandSide() instanceof SimpleName name && name.resolveBinding() instanceof IVariableBinding);
                var name = (SimpleName) assignment.getLeftHandSide();
                String key = name.resolveBinding().getKey();
                if (parameters.contains(key)) {
                    // This is the only permitted parameter write. It dominates every later unmasked read.
                    require(!normalized.contains(key) && assignment.getOperator() == Assignment.Operator.BIT_AND_ASSIGN
                        && Integer.valueOf(255).equals(assignment.getRightHandSide().resolveConstantExpressionValue()));
                    normalized.add(key);
                } else {
                    require(locals.contains(key) && List.of(Assignment.Operator.ASSIGN, Assignment.Operator.BIT_AND_ASSIGN,
                        Assignment.Operator.BIT_OR_ASSIGN, Assignment.Operator.BIT_XOR_ASSIGN).contains(assignment.getOperator()));
                    total(assignment.getRightHandSide(), parameters, normalized, locals, work);
                }
            } else if (statement instanceof ReturnStatement returned) {
                require(statement == statements.getLast());
                total(returned.getExpression(), parameters, normalized, locals, work);
            } else throw JavaValueSourceSummary.unavailable("COMPUTED_FIELD_STATEMENT"); //$NON-NLS-1$
        }
        work.charge(10L * definition.source().length());
        var exported = new JavaComputationExtractor().extractTasks(definition.unit(), definition.source(), options);
        int first = ((ASTNode) statements.getFirst()).getStartPosition();
        ASTNode last = (ASTNode) statements.getLast();
        var tasks = exported.tasks().stream().filter(task -> task.start() == first && task.start() + task.length() == last.getStartPosition() + last.getLength()).toList();
        require(tasks.size() == 1);
        var task = tasks.getFirst();
        require(task.schedule().getLast().kind() == JavaComputationTask.Kind.RETURN && task.inputBindings().size() == 2);
        var argumentIds = new ArrayList<String>();
        for (Object value : method.parameters()) {
            String key = ((SingleVariableDeclaration) value).resolveBinding().getKey();
            argumentIds.add(task.inputBindings().entrySet().stream().filter(entry -> entry.getValue().equals(key))
                .map(java.util.Map.Entry::getKey).findFirst().orElseThrow(() -> JavaValueSourceSummary.unavailable("COMPUTED_FIELD_PARAMETER"))); //$NON-NLS-1$
        }
        var prepared = ComputationOptimizer.prepare(task.plan());
        require(prepared.nodes().size() <= 256);
        String output = task.schedule().getLast().valueId();
        byte[][] values = new byte[256][256];
        var inputs = new HashMap<String, Object>();
        for (int left = 0; left < 256; left++) {
            work.charge(256L * (prepared.nodes().size() + 1));
            inputs.put(argumentIds.get(0), left);
            for (int right = 0; right < 256; right++) {
                inputs.put(argumentIds.get(1), right);
                Object value = prepared.execute(inputs).get(output);
                require(value instanceof Integer && (Integer) value >= 0 && (Integer) value <= 255);
                values[left][right] = (byte) ((Integer) value).intValue();
            }
        }
        // Existing exhaustive polynomial-table checker; this analysis table never enters generated code.
        work.charge(2_000_000);
        var checked = TableXorReductionSdk.verifyBinaryField(values).orElseThrow(() -> JavaValueSourceSummary.unavailable("COMPUTED_FIELD_PRODUCT_DIFFERS")); //$NON-NLS-1$
        var budget = work.allocate(Math.min(50_000, work.remaining()), options);
        return new Proof(BinaryFieldSdk.prepare(checked.modulus(), new IterationLimits(budget.maximumWork(), 32, budget.timeoutMillis()),
            () -> work.token().isCancelled()).verified().orElseThrow(() -> JavaValueSourceSummary.unavailable("COMPUTED_FIELD_UNAVAILABLE")), method); //$NON-NLS-1$
    }

    static void unsigned(CompilationUnit request, IMethodBinding binding, JavaValueSourceSummary.Work work) {
        require(plain(binding, 1));
        var definition = JavaSourceContext.definition(request, binding);
        if (definition == null) throw JavaValueSourceSummary.unavailable("COMPUTED_FIELD_SOURCE"); //$NON-NLS-1$
        require(definition.declaration() instanceof MethodDeclaration);
        var method = (MethodDeclaration) definition.declaration();
        require(inert(method, work) && method.getBody().statements().size() == 1);
        var match = new Match(work);
        require(match.bind("value", ((SingleVariableDeclaration) method.parameters().getFirst()).resolveBinding()) //$NON-NLS-1$
            && method.getBody().subtreeMatch(match, pattern("return value & 255;"))); //$NON-NLS-1$
    }

    private static void total(Expression expression, java.util.Set<String> parameters, java.util.Set<String> normalized,
            java.util.Set<String> locals, JavaValueSourceSummary.Work work) {
        if (expression == null) throw JavaValueSourceSummary.unavailable("COMPUTED_FIELD_SOURCE"); //$NON-NLS-1$
        require(primitive(expression.resolveTypeBinding(), "int")); //$NON-NLS-1$
        expression.accept(new ASTVisitor() {
            @Override public boolean preVisit2(ASTNode node) {
                work.charge(1);
                require(node instanceof ParenthesizedExpression || node instanceof InfixExpression || node instanceof PrefixExpression
                    || node instanceof SimpleName || node instanceof NumberLiteral);
                if (node instanceof PrefixExpression prefix) require(List.of(PrefixExpression.Operator.MINUS,
                    PrefixExpression.Operator.PLUS, PrefixExpression.Operator.COMPLEMENT).contains(prefix.getOperator()));
                if (node instanceof InfixExpression infix) require(List.of(InfixExpression.Operator.AND, InfixExpression.Operator.OR,
                    InfixExpression.Operator.XOR, InfixExpression.Operator.LEFT_SHIFT, InfixExpression.Operator.RIGHT_SHIFT_SIGNED,
                    InfixExpression.Operator.RIGHT_SHIFT_UNSIGNED, InfixExpression.Operator.PLUS, InfixExpression.Operator.MINUS,
                    InfixExpression.Operator.TIMES).contains(infix.getOperator()));
                if (node instanceof SimpleName name) {
                    require(name.resolveBinding() instanceof IVariableBinding && primitive(name.resolveTypeBinding(), "int")); //$NON-NLS-1$
                    String key = name.resolveBinding().getKey();
                    require(locals.contains(key) || normalized.contains(key) || parameters.contains(key) && masked(name));
                }
                return true;
            }
        });
    }

    private static boolean masked(SimpleName name) {
        ASTNode node = name;
        while (node.getParent() instanceof ParenthesizedExpression) node = node.getParent();
        if (!(node.getParent() instanceof InfixExpression infix) || infix.getOperator() != InfixExpression.Operator.AND
                || infix.hasExtendedOperands()) return false;
        Expression other = infix.getLeftOperand() == node ? infix.getRightOperand() : infix.getLeftOperand();
        return other.resolveConstantExpressionValue() instanceof Integer mask && mask >= 0 && mask <= 255;
    }
    static boolean inert(MethodDeclaration method, JavaValueSourceSummary.Work work) {
        if (method.getBody() == null || !(method.getParent() instanceof TypeDeclaration owner) || owner.resolveBinding() == null
                || owner.resolveBinding().getSuperclass() == null || owner.resolveBinding().getInterfaces().length != 0
                || !"java.lang.Object".equals(owner.resolveBinding().getSuperclass().getQualifiedName())) return false; //$NON-NLS-1$
        for (Object member : owner.bodyDeclarations()) {
            work.charge(1);
            if (member instanceof Initializer initializer && Modifier.isStatic(initializer.getModifiers())) return false;
            if (member instanceof FieldDeclaration fields && Modifier.isStatic(fields.getModifiers())) {
                if (!Modifier.isFinal(fields.getModifiers())) return false;
                for (Object entry : fields.fragments()) {
                    var variable = (VariableDeclarationFragment) entry;
                    if (variable.getInitializer() == null || variable.getInitializer().resolveConstantExpressionValue() == null) return false;
                }
            }
        }
        // javac can synthesize class initialization for assertions even without a source initializer.
        boolean[] noAssertions = {true};
        owner.accept(new ASTVisitor() {
            @Override public boolean preVisit2(ASTNode node) { work.charge(1); return noAssertions[0]; }
            @Override public boolean visit(AssertStatement node) { noAssertions[0] = false; return false; }
        });
        return noAssertions[0];
    }
    private static boolean plain(IMethodBinding binding, int arguments) {
        return valid(binding) && Modifier.isStatic(binding.getModifiers()) && !Modifier.isSynchronized(binding.getModifiers())
            && !Modifier.isNative(binding.getModifiers()) && !binding.isVarargs() && !binding.isGenericMethod()
            && binding.getExceptionTypes().length == 0 && primitive(binding.getReturnType(), "int") //$NON-NLS-1$
            && binding.getParameterTypes().length == arguments
            && java.util.Arrays.stream(binding.getParameterTypes()).allMatch(type -> primitive(type, "int")); //$NON-NLS-1$
    }
    static boolean staticReceiver(MethodInvocation call) {
        return call.getExpression() == null || call.getExpression() instanceof Name name && name.resolveBinding() instanceof ITypeBinding;
    }
    private static void require(boolean valid) { if (!valid) throw JavaValueSourceSummary.unavailable("COMPUTED_FIELD_SOURCE"); } //$NON-NLS-1$
}
