/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import de.regelsuche.ast.Expr;
import de.regelsuche.sdk.optimization.BinaryFieldExpressions.Field;
import de.regelsuche.sdk.optimization.BinaryFieldExpressions.Representation;
import de.regelsuche.sdk.optimization.JavaExpressions;
import de.regelsuche.sdk.optimization.NumericOperation;
import de.regelsuche.search.program.PreparedJointComputation.Node;
import java.util.Comparator;
import java.util.List;
import org.sandbox.jdt.internal.corext.fix.math.JavaComputationRegion.FieldBinding;

/** Ordinary Java rendering and structural costs of the actual source-bound scalar helper. */
final class JavaBinaryFieldEmission {
    private JavaBinaryFieldEmission() { }
    static boolean field(Expr expression) {
        return JavaExpressions.operationOf(expression).filter(operation -> operation.name().startsWith("FIELD_")).isPresent(); //$NON-NLS-1$
    }
    static boolean supported(Expr expression) {
        return !field(expression) || switch (JavaExpressions.operationOf(expression).orElseThrow()) {
            case FIELD_NORMALIZE, FIELD_MULTIPLY, FIELD_SQUARE, FIELD_POWER, FIELD_INVERSE_OR_ZERO, FIELD_LINEAR_MAP -> true;
            default -> false;
        };
    }
    private record Operation(Field field, NumericOperation operation, List<Expr> values) { }
    private static Operation decode(Expr expression) {
        var operands = JavaExpressions.operands(expression);
        int size = operands.size();
        if (size < 4 || !(JavaExpressions.literalValue(operands.get(size - 1)) instanceof Integer representation)
                || representation != Representation.POLYNOMIAL_LOW_BITS_INT.ordinal())
            throw new IllegalArgumentException("FIELD_EMISSION_REPRESENTATION"); //$NON-NLS-1$
        int degree = (Integer) JavaExpressions.literalValue(operands.get(size - 3));
        int polynomial = (Integer) JavaExpressions.literalValue(operands.get(size - 2));
        return new Operation(new Field(degree, polynomial, Representation.POLYNOMIAL_LOW_BITS_INT),
                JavaExpressions.operationOf(expression).orElseThrow(), operands.subList(0, size - 3));
    }
    private static FieldBinding binding(Operation operation, List<FieldBinding> bindings) {
        return bindings.stream().filter(binding -> binding.field().equals(operation.field())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("FIELD_SOURCE_BINDING_MISSING")); //$NON-NLS-1$
    }
    private static FieldBinding power(Operation operation, int exponent, List<FieldBinding> bindings) {
        return bindings.stream().filter(binding -> binding.field().equals(operation.field()) && !binding.powerName().isEmpty()
                && exponent >= 0 && exponent < 1 << binding.powerBits()).min(Comparator.comparingInt(FieldBinding::powerBits))
                .orElseThrow(() -> new IllegalArgumentException("FIELD_POWER_SOURCE_BINDING_MISSING")); //$NON-NLS-1$
    }
    static String expression(Expr expression, List<String> operands, List<FieldBinding> bindings) {
        var operation = decode(expression); var binding = binding(operation, bindings);
        String value = operands.getFirst();
        return switch (operation.operation()) {
            case FIELD_NORMALIZE -> "(" + value + " & " + binding.field().mask() + ")"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            case FIELD_MULTIPLY -> binding.multiplyName() + "(" + value + ", " + operands.get(1) + ")"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            case FIELD_SQUARE -> JavaBinaryFieldSource.squareExpression(binding, value);
            case FIELD_LINEAR_MAP -> {
                if (!Long.valueOf(binding.squareColumns()).equals(JavaExpressions.literalValue(operation.values().get(1))))
                    throw new IllegalArgumentException("FIELD_SQUARE_COLUMNS_DIFFER"); //$NON-NLS-1$
                yield JavaBinaryFieldSource.squareExpression(binding, value);
            }
            case FIELD_POWER, FIELD_INVERSE_OR_ZERO -> {
                int exponent = operation.operation() == NumericOperation.FIELD_POWER
                        ? (Integer) JavaExpressions.literalValue(operation.values().get(1)) : binding.field().mask() - 1;
                yield power(operation, exponent, bindings).powerName() + "(" + value + ", " + exponent + ")"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            }
            default -> throw new IllegalArgumentException("FIELD_PACKED_JAVA_EMISSION_UNQUALIFIED"); //$NON-NLS-1$
        };
    }
    static long work(Node node, List<FieldBinding> bindings) {
        if (!field(node.expression())) return node.operation() == null ? 0 : node.operation().work();
        var operation = decode(node.expression()); var binding = binding(operation, bindings);
        // The fixed loop performs fourteen elementary body/control operations per
        // bit, two input masks and a call. This is a structural model, not a timing.
        long product = 14L * binding.field().degree() + 3;
        return switch (operation.operation()) {
            case FIELD_NORMALIZE -> 1;
            case FIELD_MULTIPLY -> product;
            case FIELD_SQUARE, FIELD_LINEAR_MAP -> 5L * binding.field().degree() - 1;
            case FIELD_POWER, FIELD_INVERSE_OR_ZERO -> {
                int exponent = operation.operation() == NumericOperation.FIELD_POWER
                        ? (Integer) JavaExpressions.literalValue(operation.values().get(1)) : binding.field().mask() - 1;
                int bits = power(operation, exponent, bindings).powerBits();
                yield (bits + Integer.bitCount(exponent)) * product + 6L * bits;
            }
            default -> throw new IllegalArgumentException("FIELD_PACKED_JAVA_COST_UNQUALIFIED"); //$NON-NLS-1$
        };
    }
}
