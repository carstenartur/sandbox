/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import de.regelsuche.math.algorithms.iteration.BinaryFieldArithmetic;
import de.regelsuche.math.algorithms.iteration.IterationLimits;
import de.regelsuche.sdk.optimization.BinaryFieldExpressions.Field;
import de.regelsuche.sdk.optimization.BinaryFieldExpressions.Representation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.eclipse.jdt.core.dom.*;
import org.sandbox.jdt.internal.corext.fix.math.JavaComputationRegion.FieldBinding;

/** A bounded Java-to-field proof; method, parameter and class spellings are not selectors. */
final class JavaBinaryFieldSource {
    private JavaBinaryFieldSource() { }
    record Call(FieldBinding binding, boolean power, int exponent) { }
    record Unary(FieldBinding binding, SimpleName value) { }

    static Call resolve(CompilationUnit unit, MethodInvocation call) {
        MethodDeclaration method = declaration(unit, call);
        if (method == null) return null;
        FieldBinding multiplication = multiplication(unit, method);
        if (multiplication != null) return new Call(multiplication, false, 0);
        int bits = loopBound(method);
        if (bits < 1 || bits > 12 || !constant((Expression) call.arguments().get(1))) return null;
        int exponent = (Integer) ((Expression) call.arguments().get(1)).resolveConstantExpressionValue();
        if (exponent < 0 || exponent >= 1 << bits) return null;
        var calls = new ArrayList<MethodInvocation>();
        method.getBody().accept(new ASTVisitor() {
            @Override public boolean visit(MethodInvocation invocation) { calls.add(invocation); return true; }
        });
        if (calls.size() != 2) return null;
        MethodDeclaration product = declaration(unit, calls.getFirst());
        if (product == null || product == method) return null;
        multiplication = multiplication(unit, product);
        if (multiplication == null) return null;
        var match = parameters(method, "x", "exponent"); //$NON-NLS-1$ //$NON-NLS-2$
        match.bindings.put("multiply", product.resolveBinding().getMethodDeclaration()); //$NON-NLS-1$
        if (!matchBody(unit, match, power("power", "multiply", bits), method.getBody())) return null; //$NON-NLS-1$ //$NON-NLS-2$
        return new Call(new FieldBinding(multiplication.field(), multiplication.multiplyName(),
                method.getName().getIdentifier(), bits, multiplication.squareColumns()), true, exponent);
    }

    /** The emitted fixed column map is independently decoded from its complete Java expression. */
    static Unary unary(Expression expression, List<FieldBinding> fields, boolean square) {
        for (var field : fields) {
            var match = new Match();
            String template = square ? squareExpression(field, "value") : "value & " + field.field().mask(); //$NON-NLS-1$ //$NON-NLS-2$
            if (!(expression.getRoot() instanceof CompilationUnit unit)
                    || !JavaSourceContext.chargeSourceWork(unit, template.length())) return null;
            var parser = ASTParser.newParser(AST.getJLSLatest());
            parser.setKind(ASTParser.K_EXPRESSION);
            parser.setSource(template.toCharArray());
            if (match.node(parser.createAST(null), expression) && match.names.get("value") instanceof SimpleName value) //$NON-NLS-1$
                return new Unary(field, value);
        }
        return null;
    }

    static String squareExpression(FieldBinding binding, String value) {
        var columns = new ArrayList<String>();
        for (int bit = 0; bit < binding.field().degree(); bit++) {
            int column = (int) ((binding.squareColumns() >>> (8 * bit)) & 255);
            columns.add("(" + column + " & -((" + value + " >>> " + bit + ") & 1))"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
        }
        return "(" + String.join(" ^ ", columns) + ")"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
    }

    static List<String> replayHelpers(List<FieldBinding> fields) {
        var helpers = new LinkedHashMap<String, String>();
        for (var field : fields) {
            helper(helpers, field.multiplyName(), multiply(field.multiplyName(), field.field()));
            if (!field.powerName().isEmpty()) helper(helpers, field.powerName(),
                    power(field.powerName(), field.multiplyName(), field.powerBits()));
        }
        return List.copyOf(helpers.values());
    }
    /** Reprove the fresh Java definitions even if emission contains only a column map. */
    static List<FieldBinding> replayFields(CompilationUnit unit) {
        var fields = new ArrayList<FieldBinding>();
        unit.accept(new ASTVisitor() {
            @Override public boolean visit(MethodDeclaration method) {
                if (method.getBody() != null && method.getLength() <= 2_048 && eligible(method.resolveBinding())
                        && JavaSourceContext.chargeSourceWork(unit, method.getLength())) {
                    var binding = multiplication(unit, method);
                    if (binding != null) fields.add(binding);
                }
                return false;
            }
        });
        return List.copyOf(fields);
    }
    private static void helper(Map<String, String> helpers, String name, String source) {
        String old = helpers.putIfAbsent(name, source);
        if (old != null && !old.equals(source)) throw new IllegalArgumentException("FIELD_HELPER_BINDING_COLLISION"); //$NON-NLS-1$
    }

    private static FieldBinding multiplication(CompilationUnit unit, MethodDeclaration method) {
        int degree = loopBound(method);
        if (degree < 2 || degree > 8) return null;
        var polynomials = new LinkedHashSet<Integer>();
        method.getBody().accept(new ASTVisitor() {
            @Override public void preVisit(ASTNode node) {
                if (node instanceof Expression expression && constant(expression)) {
                    int value = (Integer) expression.resolveConstantExpressionValue();
                    if (value >= 1 << degree && value < 1 << (degree + 1)) polynomials.add(value);
                }
            }
        });
        if (polynomials.size() != 1) return null;
        var field = new Field(degree, polynomials.iterator().next(), Representation.POLYNOMIAL_LOW_BITS_INT);
        if (!matchBody(unit, parameters(method, "x", "y"), multiply("multiply", field), method.getBody())) return null; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        // The small domain check and at most eight degree-sized column products
        // are reserved together from the same existing source account.
        if (!JavaSourceContext.chargeSourceWork(unit, 512)) return null;
        var checked = BinaryFieldArithmetic.verifyDomain(field.polynomial(), degree, new IterationLimits(512, 8, 1_000),
                () -> !JavaSourceContext.chargeSourceWork(unit, 0));
        if (checked.verified().isEmpty()) return null;
        long columns = 0;
        for (int bit = 0; bit < degree; bit++) columns |= (long) checked.verified().orElseThrow().multiply(1 << bit, 1 << bit) << (8 * bit);
        return new FieldBinding(field, method.getName().getIdentifier(), "", 0, columns); //$NON-NLS-1$
    }

    private static MethodDeclaration declaration(CompilationUnit unit, MethodInvocation call) {
        IMethodBinding binding = call.resolveMethodBinding();
        if (!eligible(binding) || call.arguments().size() != 2 || !sameCaller(call, binding)
                || call.getExpression() != null && (!(call.getExpression() instanceof Name name)
                    || !(name.resolveBinding() instanceof ITypeBinding))) return null;
        if (!(unit.findDeclaringNode(binding.getMethodDeclaration()) instanceof MethodDeclaration method)
                || method.getBody() == null || method.getLength() > 2_048 || !eligible(method.resolveBinding())
                || !same(binding.getMethodDeclaration(), method.resolveBinding().getMethodDeclaration())
                || !JavaSourceContext.chargeSourceWork(unit, method.getLength())) return null;
        return method;
    }
    private static boolean eligible(IMethodBinding method) {
        if (!valid(method) || method.isConstructor() || method.isVarargs() || method.isGenericMethod()
                || method.isParameterizedMethod() || method.getExceptionTypes().length != 0
                || !integer(method.getReturnType()) || method.getParameterTypes().length != 2
                || !integer(method.getParameterTypes()[0]) || !integer(method.getParameterTypes()[1])) return false;
        int modifiers = method.getModifiers();
        return Modifier.isPrivate(modifiers) && Modifier.isStatic(modifiers) && !Modifier.isSynchronized(modifiers)
                && !Modifier.isNative(modifiers) && !Modifier.isAbstract(modifiers);
    }
    private static boolean sameCaller(ASTNode call, IMethodBinding binding) {
        for (ASTNode node = call.getParent(); node != null; node = node.getParent())
            if (node instanceof MethodDeclaration method)
                return valid(method.resolveBinding()) && same(method.resolveBinding().getDeclaringClass(), binding.getDeclaringClass());
        return false;
    }
    private static int loopBound(MethodDeclaration method) {
        var loops = new ArrayList<ForStatement>();
        method.getBody().accept(new ASTVisitor() {
            @Override public boolean visit(ForStatement loop) { loops.add(loop); return true; }
        });
        if (loops.size() != 1 || !(loops.getFirst().getExpression() instanceof InfixExpression bound)
                || bound.getOperator() != InfixExpression.Operator.LESS || !bound.extendedOperands().isEmpty()
                || !constant(bound.getRightOperand())) return -1;
        return (Integer) bound.getRightOperand().resolveConstantExpressionValue();
    }
    private static Match parameters(MethodDeclaration method, String first, String second) {
        var match = new Match();
        match.bindings.put(first, ((SingleVariableDeclaration) method.parameters().getFirst()).resolveBinding());
        match.bindings.put(second, ((SingleVariableDeclaration) method.parameters().get(1)).resolveBinding());
        return match;
    }
    private static boolean constant(Expression expression) {
        return expression.getRoot() instanceof CompilationUnit unit && JavaConstantSource.value(unit, expression) instanceof Integer;
    }
    private static Block body(String method) {
        var parser = ASTParser.newParser(AST.getJLSLatest());
        parser.setKind(ASTParser.K_CLASS_BODY_DECLARATIONS); parser.setSource(method.toCharArray());
        return ((TypeDeclaration) parser.createAST(null)).getMethods()[0].getBody();
    }
    private static boolean matchBody(CompilationUnit unit, Match match, String template, Block actual) {
        return JavaSourceContext.chargeSourceWork(unit, template.length()) && match.node(body(template), actual);
    }
    private static String multiply(String name, Field field) {
        return """
                private static int ${name}(int x, int y) {
                    x &= ${mask}; y &= ${mask};
                    int result = 0;
                    for (int i = 0; i < ${degree}; i++) {
                        result ^= x & -(y & 1);
                        y >>>= 1;
                        int carry = (x >>> ${shift}) & 1;
                        x = ((x << 1) ^ (${polynomial} & -carry)) & ${mask};
                    }
                    return result;
                }
                """.replace("${name}", name).replace("${mask}", Integer.toString(field.mask())) //$NON-NLS-1$ //$NON-NLS-2$
                .replace("${degree}", Integer.toString(field.degree())).replace("${shift}", Integer.toString(field.degree() - 1)) //$NON-NLS-1$ //$NON-NLS-2$
                .replace("${polynomial}", Integer.toString(field.polynomial())); //$NON-NLS-1$
    }
    private static String power(String name, String multiply, int bits) {
        return """
                private static int ${name}(int x, int exponent) {
                    int result = 1;
                    for (int i = 0; i < ${bits}; i++) {
                        if ((exponent & (1 << i)) != 0) result = ${multiply}(result, x);
                        x = ${multiply}(x, x);
                    }
                    return result;
                }
                """.replace("${name}", name).replace("${bits}", Integer.toString(bits)).replace("${multiply}", multiply); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
    }

    /** Alpha matching uses actual bindings. Constant slots admit only effect-free int constants. */
    private static final class Match {
        final Map<String, IBinding> bindings = new HashMap<>();
        final Map<String, ASTNode> names = new HashMap<>();
        boolean node(ASTNode pattern, ASTNode actual) {
            while (pattern instanceof ParenthesizedExpression parenthesized) pattern = parenthesized.getExpression();
            while (actual instanceof ParenthesizedExpression parenthesized) actual = parenthesized.getExpression();
            if (pattern == null || actual == null) return pattern == actual;
            if (pattern instanceof NumberLiteral literal && actual instanceof Expression expression)
                return constant(expression) && Integer.parseInt(literal.getToken()) == (Integer) expression.resolveConstantExpressionValue();
            if (pattern instanceof SimpleName name && actual instanceof SimpleName found) {
                IBinding binding = found.resolveBinding();
                if (!valid(binding) || binding instanceof IVariableBinding variable && (variable.isField() || !integer(variable.getType()))) return false;
                IBinding previous = bindings.get(name.getIdentifier());
                if (previous != null) return same(previous, binding);
                if (bindings.values().stream().anyMatch(known -> same(known, binding))) return false;
                bindings.put(name.getIdentifier(), binding); names.put(name.getIdentifier(), found); return true;
            }
            if (pattern.getNodeType() != actual.getNodeType()) return false;
            for (Object property : pattern.structuralPropertiesForType()) {
                var descriptor = (StructuralPropertyDescriptor) property;
                Object expected = pattern.getStructuralProperty(descriptor), found = actual.getStructuralProperty(descriptor);
                if (descriptor.isChildProperty()) { if (!node((ASTNode) expected, (ASTNode) found)) return false; }
                else if (descriptor.isChildListProperty()) {
                    List<?> left = (List<?>) expected, right = (List<?>) found;
                    if (left.size() != right.size()) return false;
                    for (int i = 0; i < left.size(); i++) if (!node((ASTNode) left.get(i), (ASTNode) right.get(i))) return false;
                } else if (!Objects.equals(expected, found)) return false;
            }
            return true;
        }
    }
    private static boolean integer(ITypeBinding type) { return valid(type) && type.isPrimitive() && "int".equals(type.getName()); } //$NON-NLS-1$
    private static boolean valid(IBinding binding) { return binding != null && !binding.isRecovered() && binding.getKey() != null; }
    private static boolean same(IBinding left, IBinding right) { return valid(left) && valid(right) && left.getKey().equals(right.getKey()); }
}
