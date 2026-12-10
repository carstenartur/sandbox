/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.internal.corext.fix.math;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.jdt.core.dom.*;

import de.regelsuche.ast.Expr;
import de.regelsuche.ast.VariableExpr;
import de.regelsuche.math.algorithms.polynomial.RationalDenominatorReduction.Coefficient;
import de.regelsuche.sdk.optimization.*;
import de.regelsuche.search.program.JointComputationPlan;

/** Closed source projection of a two-component residue value. No class name supplies a field law. */
final class JavaQuadraticValueSource {
    private JavaQuadraticValueSource() { }
    record Operations(IMethodBinding add, IMethodBinding multiply, IMethodBinding square, IMethodBinding inverse) { }
    record Domain(JavaValueAccess.Access access, Operations operations, BigInteger modulus,
            JavaValueSourceSummary.Session constants, JavaValueSourceSummary.Value scope, List<VerificationEvidence> laws,
            List<JavaValueSourceSummary.StaticValue> statics) {
        Domain { laws = List.copyOf(laws); statics = List.copyOf(statics); }
    }

    static Domain prove(CompilationUnit ast, Operations operations, MathCleanUpOptions options,
            JavaValueSourceSummary.Work work) {
        var type = operations.multiply().getDeclaringClass();
        for (var method : List.of(operations.add(), operations.multiply(), operations.square(), operations.inverse())) {
            work.charge(1);
            require(method.getDeclaringClass().isEqualTo(type) && method.getReturnType().isEqualTo(type)
                && !Modifier.isStatic(method.getModifiers()), "QUADRATIC_VALUE_OPERATION_TYPE"); //$NON-NLS-1$
        }
        var session = new JavaValueSourceSummary.Session(ast, options, work);
        var shape = session.shape(type);
        require(shape.components().size() == 2 && shape.components().stream().allMatch(component -> component.shape() == null),
            "QUADRATIC_VALUE_COMPONENTS"); //$NON-NLS-1$
        var access = JavaValueAccess.discover(ast, session, type, work);
        var uses = new JavaValueUseProof(ast, session, work);
        uses.freshSourceMethod(operations.add()); uses.freshSourceMethod(operations.multiply());
        uses.freshSourceMethod(operations.square()); uses.freshSourceMethod(operations.inverse());

        // Existing independent algebra/inverse proofs remain mandatory. Their conditional inverse
        // premise alone is not a license to skip the source predicate or assume a unit input.
        var inverse = JavaValueInverseProof.prove(ast, type, operations.multiply(), operations.square(),
            operations.inverse(), options, work);
        BigInteger modulus = inverse.algebra().modulus();
        require(modulus.compareTo(BigInteger.ONE) > 0, "QUADRATIC_VALUE_MODULUS"); //$NON-NLS-1$
        zeroPredicate(ast, inverse.later().rejection(), shape, work);
        var laws = new ArrayList<VerificationEvidence>();
        inverse.algebra().laws().forEach(law -> laws.add(law.proof())); laws.addAll(inverse.inverseLaws());

        var left = session.symbolic(shape, "quadraticLeft"); //$NON-NLS-1$
        var right = session.symbolic(shape, "quadraticRight"); //$NON-NLS-1$
        Expr a = component(left, 0), b = component(left, 1), c = component(right, 0), d = component(right, 1);
        var product = value(session.invoke(operations.multiply(), left, List.of(right)));
        var multiplication = session.summary(product);
        laws.add(verify(multiplication.plan(), multiplication.plan().withOutputs(List.of(
            mod(op(NumericOperation.SUBTRACT, op(NumericOperation.MULTIPLY, a, c), op(NumericOperation.MULTIPLY, b, d)), modulus),
            mod(op(NumericOperation.ADD, op(NumericOperation.MULTIPLY, a, d), op(NumericOperation.MULTIPLY, b, c)), modulus))),
            multiplication.assumptions(), options, work));
        var added = value(session.invoke(operations.add(), left, List.of(right)));
        var addition = session.summary(added);
        for (var occurrence : addition.trace().occurrences()) total(occurrence.expression(), modulus, work, new IdentityHashMap<>());
        laws.add(verify(addition.plan(), addition.plan().withOutputs(List.of(
            mod(op(NumericOperation.ADD, a, c), modulus), mod(op(NumericOperation.ADD, b, d), modulus))),
            addition.assumptions(), options, work));
        session.requireInitializedOwners(shape);

        // Bind the scalar inverse's actual operand to the quadratic norm. An inverse law
        // conditional on an unrelated partial operation would not establish this admission.
        var projection = inverse.later();
        var inputs = projection.summary().inputs();
        require(inputs.size() == 2, "QUADRATIC_VALUE_INVERSE_INPUTS"); //$NON-NLS-1$
        Expr u = new VariableExpr(inputs.get(0).id()), v = new VariableExpr(inputs.get(1).id());
        Expr norm = JavaExpressions.operands(projection.inverse().expression()).getFirst();
        var actualNorm = new JointComputationPlan(projection.summary().plan().inputs(), Map.of(),
            List.of(new JointComputationPlan.Output("norm", NumericKind.BIG_INTEGER.type(), norm))); //$NON-NLS-1$
        laws.add(verify(actualNorm, actualNorm.withOutputs(List.of(mod(op(NumericOperation.ADD,
            op(NumericOperation.MULTIPLY, u, u), op(NumericOperation.MULTIPLY, v, v)), modulus))),
            projection.summary().assumptions(), options, work));

        var statics = new LinkedHashMap<String, JavaValueSourceSummary.StaticValue>();
        for (var constant : inverse.statics()) statics.put(constant.field().getKey(), constant);
        for (var constant : addition.staticValues()) statics.put(constant.field().getKey(), constant);
        return new Domain(access, operations, modulus, session, added, laws, new ArrayList<>(statics.values()));
    }

    static Coefficient coefficient(Expression expression, Domain domain, JavaValueSourceSummary.Work work) {
        var result = value(domain.constants().project(expression, Map.of()));
        require(result.shape().type().isEqualTo(domain.access().shape().type()), "QUADRATIC_VALUE_COEFFICIENT_TYPE"); //$NON-NLS-1$
        domain.constants().requireInitializedOwners(domain.access().shape());
        return coefficient(result, domain.modulus(), work);
    }

    static Coefficient emittedCoefficient(Expression expression, Domain domain, JavaValueSourceSummary.Work work) {
        require(expression instanceof MethodInvocation, "QUADRATIC_VALUE_COEFFICIENT_FACTORY"); //$NON-NLS-1$
        var call = (MethodInvocation) expression;
        require(call.resolveMethodBinding() != null && call.resolveMethodBinding().isEqualTo(domain.access().factory()),
            "QUADRATIC_VALUE_COEFFICIENT_FACTORY"); //$NON-NLS-1$
        return coefficient(expression, domain, work);
    }

    static String construct(Coefficient coefficient, Domain domain, JavaValueSourceSummary.Work work) {
        var arguments = List.<JavaValueSourceSummary.Term>of(new JavaValueSourceSummary.Scalar(JavaExpressions.literal(coefficient.real())),
            new JavaValueSourceSummary.Scalar(JavaExpressions.literal(coefficient.imaginary())));
        var created = value(domain.constants().invoke(domain.access().factory(), null, arguments));
        require(coefficient.equals(coefficient(created, domain.modulus(), work)), "QUADRATIC_VALUE_FACTORY_VALUES"); //$NON-NLS-1$
        domain.constants().requireInitializedOwners(domain.access().shape());
        return domain.access().construct(List.of(literal(coefficient.real()), literal(coefficient.imaginary())));
    }

    static List<JavaValueSourceSummary.StaticValue> statics(Domain domain) {
        var values = new LinkedHashMap<String, JavaValueSourceSummary.StaticValue>();
        domain.statics().forEach(value -> values.put(value.field().getKey(), value));
        for (var value : domain.constants().summary(domain.scope()).staticValues())
            values.put(value.field().getKey(), value);
        return List.copyOf(values.values());
    }

    private static Coefficient coefficient(JavaValueSourceSummary.Value value, BigInteger modulus, JavaValueSourceSummary.Work work) {
        BigInteger real = JavaFixedPowerConstant.scalar(component(value, 0), work);
        BigInteger imaginary = JavaFixedPowerConstant.scalar(component(value, 1), work);
        require(real.signum() >= 0 && imaginary.signum() >= 0 && real.compareTo(modulus) < 0 && imaginary.compareTo(modulus) < 0,
            "QUADRATIC_VALUE_COEFFICIENT_RANGE"); //$NON-NLS-1$
        return new Coefficient(real, imaginary);
    }

    private static VerificationEvidence verify(JointComputationPlan source, JointComputationPlan target,
            Set<SemanticAssumption> assumptions, MathCleanUpOptions options, JavaValueSourceSummary.Work work) {
        long allowance = Math.min(250_000, work.remaining() / 4);
        require(allowance > 0, "QUADRATIC_VALUE_WORK"); //$NON-NLS-1$
        var trace = new ArrayList<SourceEvaluationTrace.Occurrence>();
        var visited = new IdentityHashMap<Expr, Boolean>();
        for (var output : source.outputs()) trace(output.expression(), trace, visited, work);
        var request = new OptimizationRequest(source, new SourceEvaluationTrace(trace), Set.of(NumericKind.BIG_INTEGER),
            ComputationOptimizer.SEMANTICS_REVISION, assumptions, SafetyProfile.PRESERVE_JAVA, options.goal(),
            work.allocate(allowance, options), CheckedPolicy.NONE);
        var checked = new ComputationOptimizer().verify(request, target, work.token()); work.check();
        if (checked instanceof VerificationResult.BudgetExceeded exhausted && exhausted.work() > allowance)
            work.charge(exhausted.work() - allowance);
        if (!(checked instanceof VerificationResult.Verified verified))
            throw unavailable("QUADRATIC_VALUE_FORMULA: " + checked); //$NON-NLS-1$
        return verified.evidence();
    }

    private static void trace(Expr expression, List<SourceEvaluationTrace.Occurrence> result,
            IdentityHashMap<Expr, Boolean> visited, JavaValueSourceSummary.Work work) {
        work.charge(1);
        if (visited.put(expression, Boolean.TRUE) != null || expression instanceof VariableExpr || JavaExpressions.isLiteral(expression)) return;
        for (var operand : JavaExpressions.operands(expression)) trace(operand, result, visited, work);
        result.add(new SourceEvaluationTrace.Occurrence("quadraticLaw" + result.size(), expression, //$NON-NLS-1$
            NumericKind.BIG_INTEGER, NumericKind.BIG_INTEGER));
    }

    private static void total(Expr expression, BigInteger modulus, JavaValueSourceSummary.Work work, IdentityHashMap<Expr, Boolean> seen) {
        work.charge(1);
        if (seen.put(expression, Boolean.TRUE) != null || expression instanceof VariableExpr || JavaExpressions.isLiteral(expression)) return;
        var operation = JavaExpressions.operationOf(expression).orElseThrow(() -> unavailable("QUADRATIC_VALUE_TOTAL")); //$NON-NLS-1$
        var operands = JavaExpressions.operands(expression);
        require(operation == NumericOperation.ADD || operation == NumericOperation.SUBTRACT || operation == NumericOperation.MULTIPLY
            || operation == NumericOperation.NEGATE || operation == NumericOperation.MOD && operands.get(1).equals(JavaExpressions.literal(modulus)),
            "QUADRATIC_VALUE_TOTAL"); //$NON-NLS-1$
        for (var operand : operands) total(operand, modulus, work, seen);
    }

    private static void zeroPredicate(CompilationUnit ast, IMethodBinding method, JavaValueSourceSummary.Shape shape,
            JavaValueSourceSummary.Work work) {
        work.charge(1);
        var definition = JavaSourceContext.definition(ast, method.getMethodDeclaration());
        if (definition == null || !(definition.declaration() instanceof MethodDeclaration declaration))
            throw unavailable("QUADRATIC_VALUE_ZERO_SOURCE"); //$NON-NLS-1$
        require(declaration.getBody() != null && declaration.getBody().statements().size() == 1
            && declaration.getBody().statements().getFirst() instanceof ReturnStatement, "QUADRATIC_VALUE_ZERO_BODY"); //$NON-NLS-1$
        var returned = ((ReturnStatement) declaration.getBody().statements().getFirst()).getExpression();
        require(returned instanceof InfixExpression, "QUADRATIC_VALUE_ZERO_PREDICATE"); //$NON-NLS-1$
        var both = (InfixExpression) returned;
        require(both.getOperator() == InfixExpression.Operator.CONDITIONAL_AND && !both.hasExtendedOperands(), "QUADRATIC_VALUE_ZERO_PREDICATE"); //$NON-NLS-1$
        var fields = new HashSet<String>();
        for (Expression operand : List.of(both.getLeftOperand(), both.getRightOperand())) {
            work.charge(1);
            require(operand instanceof InfixExpression, "QUADRATIC_VALUE_ZERO_COMPONENT"); //$NON-NLS-1$
            var zero = (InfixExpression) operand;
            require(zero.getOperator() == InfixExpression.Operator.EQUALS && !zero.hasExtendedOperands()
                && zero.getRightOperand() instanceof NumberLiteral && Integer.valueOf(0).equals(zero.getRightOperand().resolveConstantExpressionValue())
                && zero.getLeftOperand() instanceof MethodInvocation, "QUADRATIC_VALUE_ZERO_COMPONENT"); //$NON-NLS-1$
            var sign = (MethodInvocation) zero.getLeftOperand();
            require(sign.resolveMethodBinding() != null && JavaValueSourceSummary.big(sign.resolveMethodBinding().getDeclaringClass())
                && sign.getName().getIdentifier().equals("signum") && sign.arguments().isEmpty(), "QUADRATIC_VALUE_ZERO_SIGN"); //$NON-NLS-1$ //$NON-NLS-2$
            var field = JavaValueSourceSummary.variable(sign.getExpression());
            if (field == null) throw unavailable("QUADRATIC_VALUE_ZERO_FIELD"); //$NON-NLS-1$
            require(shape.components().stream().anyMatch(component -> component.field().isEqualTo(field))
                && (sign.getExpression() instanceof SimpleName || sign.getExpression() instanceof FieldAccess access
                    && access.getExpression() instanceof ThisExpression self && self.getQualifier() == null), "QUADRATIC_VALUE_ZERO_FIELD"); //$NON-NLS-1$
            require(fields.add(field.getKey()), "QUADRATIC_VALUE_ZERO_DUPLICATE"); //$NON-NLS-1$
        }
    }

    static String literal(BigInteger value) { return "new java.math.BigInteger(\"" + value + "\")"; } //$NON-NLS-1$ //$NON-NLS-2$
    static Expr component(JavaValueSourceSummary.Value value, int i) { return JavaValueSourceSummary.scalar(value.components().get(i)); }
    private static Expr mod(Expr value, BigInteger modulus) { return op(NumericOperation.MOD, value, JavaExpressions.literal(modulus)); }
    private static Expr op(NumericOperation operation, Expr... values) { return JavaExpressions.operation(NumericKind.BIG_INTEGER, operation, values); }
    private static JavaValueSourceSummary.Value value(JavaValueSourceSummary.Term term) {
        require(term instanceof JavaValueSourceSummary.Value, "QUADRATIC_VALUE_RESULT"); return (JavaValueSourceSummary.Value) term; //$NON-NLS-1$
    }
    static void require(boolean valid, String reason) { if (!valid) throw unavailable(reason); }
    static IllegalArgumentException unavailable(String reason) { return new IllegalArgumentException(reason); }
}
